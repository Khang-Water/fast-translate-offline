"""
Reference inference for spoken-norm WITHOUT regtag/collator/generate().

Why this exists: the repo's infer.py relies on model.generate(), but
get_encoder() never derives `spoken_idx` from the tagging head, so
_prepare_decoder_input_ids_for_generation() would AttributeError. The author's
real inference must compute spoken-phrase spans from the tagging output
externally. This file does exactly that, and is the executable spec we port to
ONNX + Kotlin.

Pipeline:
  1. tokenize full text -> input_ids (<s> ... </s>), attention_mask
  2. encoder -> last_hidden_state (1xLx768)
  3. tagging head (Linear 768->3) -> argmax per subtoken -> O(0)/B(1)/I(2)
  4. group B(I)* runs into spoken-phrase spans (subtoken ranges)
  5. for each span: greedy-decode (copy-attention fused inside decoder),
     no_repeat_ngram_size=3, eos=2, start=0
  6. splice: O subtokens pass through literally; spans replaced by decoded text
"""
import os
import sys
import torch

os.environ["CUDA_VISIBLE_DEVICES"] = ""
torch.set_grad_enabled(False)

import model_handling
from model_handling import EncoderDecoderSpokenNorm

MODEL_ID = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ckpt-taggen")

# params that MUST come from the checkpoint (random-init => wrong checkpoint)
CRITICAL = ["spoken_tagging_classifier", "copy_attention_layer", "dense_query_copy"]

BOS, PAD, EOS, UNK = 0, 1, 2, 3


def load():
    tok = model_handling.init_tokenizer()
    model, info = EncoderDecoderSpokenNorm.from_pretrained(MODEL_ID, output_loading_info=True)
    missing = [k for k in info.get("missing_keys", []) if any(c in k for c in CRITICAL)]
    if missing:
        raise RuntimeError(f"checkpoint missing critical weights (wrong ckpt?): {missing}")
    print("weight load OK; no critical missing keys")
    model.eval()
    return tok, model


def group_spans(tags):
    """tags: list[int] over subtokens (0=O,1=B,2=I). Return list of (start,end)."""
    spans = []
    i = 0
    n = len(tags)
    while i < n:
        if tags[i] == 1:  # B
            j = i + 1
            while j < n and tags[j] == 2:  # I
                j += 1
            spans.append((i, j))
            i = j
        else:
            i += 1
    return spans


def _banned_by_ngram(prev_ids, no_repeat):
    """Return set of token ids banned to avoid repeating an (no_repeat)-gram."""
    if no_repeat <= 0 or len(prev_ids) < no_repeat - 1:
        return set()
    banned = set()
    prefix = tuple(prev_ids[-(no_repeat - 1):])
    for k in range(len(prev_ids) - no_repeat + 1):
        gram = tuple(prev_ids[k:k + no_repeat])
        if gram[:-1] == prefix:
            banned.add(gram[-1])
    return banned


def decode_span(model, span_hidden, max_len=500, no_repeat=3):
    """span_hidden: 1xSx768. Greedy decode -> list of token ids (no bos/eos)."""
    enc_mask = torch.ones(1, span_hidden.size(1), dtype=torch.long)
    dec_ids = [BOS]
    out_ids = []
    for _ in range(max_len):
        inp = torch.tensor([dec_ids], dtype=torch.long)
        out = model.decoder(
            input_ids=inp,
            encoder_hidden_states=span_hidden,
            encoder_attention_mask=enc_mask,
            use_cache=False,
            return_dict=True,
        )
        logits = out.logits[0, -1].clone()  # (V,)
        for b in _banned_by_ngram(dec_ids, no_repeat):
            logits[b] = -float("inf")
        nxt = int(torch.argmax(logits).item())
        if nxt == EOS:
            break
        out_ids.append(nxt)
        dec_ids.append(nxt)
    return out_ids


def normalize(tok, model, text, debug=False):
    enc = tok([text])
    input_ids = torch.tensor(enc["input_ids"], dtype=torch.long)
    attn = torch.tensor(enc["attention_mask"], dtype=torch.long)
    eo = model.encoder(input_ids=input_ids, attention_mask=attn, return_dict=True)
    hidden = eo[0]  # 1xLx768
    tagging = model.spoken_tagging_classifier(hidden)  # dropout==identity in eval
    tags = tagging.argmax(-1)[0].tolist()
    pieces = tok.convert_ids_to_tokens(input_ids[0].tolist())

    if debug:
        print("  pieces:", pieces)
        print("  tags  :", tags)

    spans = group_spans(tags)
    # build output by walking subtoken positions; skip <s>/</s> (pos 0 and last)
    out_pieces = []  # list of (kind, text) kind in {'lit','norm'}
    span_starts = {s: e for (s, e) in spans}
    i = 0
    L = len(pieces)
    while i < L:
        if pieces[i] in ("<s>", "</s>"):
            i += 1
            continue
        if i in span_starts:
            e = span_starts[i]
            span_hidden = hidden[:, i:e, :]
            out_ids = decode_span(model, span_hidden)
            norm_pieces = tok.convert_ids_to_tokens(out_ids)
            norm_text = tok.sp_model.DecodePieces(norm_pieces)
            if debug:
                print(f"  span[{i}:{e}] {tok.sp_model.DecodePieces(pieces[i:e])!r} -> {norm_text!r}")
            out_pieces.append(("norm", norm_text))
            i = e
        else:
            out_pieces.append(("lit", pieces[i]))
            i += 1

    # reconstruct: literal pieces -> DecodePieces; norm chunks inserted as words
    # Join by collecting literal piece runs and decoding them with SP, inserting norms.
    result = []
    lit_buf = []
    for kind, val in out_pieces:
        if kind == "lit":
            lit_buf.append(val)
        else:
            if lit_buf:
                result.append(tok.sp_model.DecodePieces(lit_buf))
                lit_buf = []
            result.append(val)
    if lit_buf:
        result.append(tok.sp_model.DecodePieces(lit_buf))
    return " ".join(p for p in result if p != "")


TESTS = [
    "tám giờ chín phút ngày mười tám tháng năm hai nghìn không trăm hai mươi hai",
    "hai tám tháng tư",
    "ba giờ năm mươi lăm phút",
    "giảm năm mươi phần trăm",
    "gọi cho tôi số không chín một hai ba bốn năm sáu bảy",
    "tôi có hai mươi ba người",
]

if __name__ == "__main__":
    tok, model = load()
    print("loaded. vocab_size(dict)=", tok.vocab_size)
    for t in TESTS:
        print("\nIN :", t)
        out = normalize(tok, model, t, debug=True)
        print("OUT:", out)
