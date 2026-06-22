"""
Export spoken-norm to two ONNX graphs for on-device (Android) inference.

  encoder.onnx : input_ids(1xL), attention_mask(1xL)
                 -> last_hidden_state(1xLx768), tagging_logits(1xLx3)
  decoder.onnx : decoder_input_ids(1xT), encoder_hidden_states(1xSx768),
                 encoder_attention_mask(1xS)
                 -> logits(1xTxV)   [copy-attention fused, no bias, no KV cache]

Then verifies ONNX==PyTorch (Gate A). Quantization is a separate step.
"""
import os
import sys
import numpy as np
import torch

os.environ["CUDA_VISIBLE_DEVICES"] = ""
torch.set_grad_enabled(False)

import model_handling
from model_handling import EncoderDecoderSpokenNorm

MODEL_ID = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ckpt-taggen")
OUT = os.path.join(os.path.dirname(__file__), "onnx-out")
OPSET = 13


class EncoderWrapper(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.encoder = model.encoder
        self.tagging = model.spoken_tagging_classifier

    def forward(self, input_ids, attention_mask):
        h = self.encoder(input_ids=input_ids, attention_mask=attention_mask, return_dict=True)[0]
        return h, self.tagging(h)


class DecoderWrapper(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.decoder = model.decoder

    def forward(self, decoder_input_ids, encoder_hidden_states, encoder_attention_mask):
        return self.decoder(
            input_ids=decoder_input_ids,
            encoder_hidden_states=encoder_hidden_states,
            encoder_attention_mask=encoder_attention_mask,
            use_cache=False,
            return_dict=True,
        ).logits


def main():
    os.makedirs(OUT, exist_ok=True)
    tok = model_handling.init_tokenizer()
    model = EncoderDecoderSpokenNorm.from_pretrained(MODEL_ID).eval()

    enc_w = EncoderWrapper(model).eval()
    dec_w = DecoderWrapper(model).eval()

    # sample inputs
    text = "tám giờ chín phút ngày mười tám tháng năm hai nghìn không trăm hai mươi hai"
    e = tok([text])
    input_ids = torch.tensor(e["input_ids"], dtype=torch.long)
    attn = torch.tensor(e["attention_mask"], dtype=torch.long)

    # ---- encoder export ----
    enc_path = os.path.join(OUT, "encoder.onnx")
    torch.onnx.export(
        enc_w, (input_ids, attn), enc_path,
        input_names=["input_ids", "attention_mask"],
        output_names=["last_hidden_state", "tagging_logits"],
        dynamic_axes={
            "input_ids": {0: "b", 1: "L"},
            "attention_mask": {0: "b", 1: "L"},
            "last_hidden_state": {0: "b", 1: "L"},
            "tagging_logits": {0: "b", 1: "L"},
        },
        opset_version=OPSET, do_constant_folding=True,
    )
    print("[export] encoder ->", enc_path)

    # decoder sample: one span's hidden states
    with torch.no_grad():
        h = model.encoder(input_ids=input_ids, attention_mask=attn, return_dict=True)[0]
    span_hidden = h[:, 1:5, :].contiguous()  # arbitrary span
    span_mask = torch.ones(1, span_hidden.size(1), dtype=torch.long)
    dec_ids = torch.tensor([[0, 100, 200]], dtype=torch.long)

    dec_path = os.path.join(OUT, "decoder.onnx")
    torch.onnx.export(
        dec_w, (dec_ids, span_hidden, span_mask), dec_path,
        input_names=["decoder_input_ids", "encoder_hidden_states", "encoder_attention_mask"],
        output_names=["logits"],
        dynamic_axes={
            "decoder_input_ids": {0: "b", 1: "T"},
            "encoder_hidden_states": {0: "b", 1: "S"},
            "encoder_attention_mask": {0: "b", 1: "S"},
            "logits": {0: "b", 1: "T"},
        },
        opset_version=OPSET, do_constant_folding=True,
    )
    print("[export] decoder ->", dec_path)

    # ---- parity (Gate A) ----
    import onnxruntime as ort
    enc_sess = ort.InferenceSession(enc_path, providers=["CPUExecutionProvider"])
    dec_sess = ort.InferenceSession(dec_path, providers=["CPUExecutionProvider"])

    pt_h, pt_tag = enc_w(input_ids, attn)
    on_h, on_tag = enc_sess.run(None, {"input_ids": input_ids.numpy(), "attention_mask": attn.numpy()})
    enc_h_err = float(np.abs(pt_h.numpy() - on_h).max())
    enc_tag_err = float(np.abs(pt_tag.numpy() - on_tag).max())
    tag_argmax_match = bool((pt_tag.argmax(-1).numpy() == on_tag.argmax(-1)).all())

    pt_logits = dec_w(dec_ids, span_hidden, span_mask)
    on_logits = dec_sess.run(None, {
        "decoder_input_ids": dec_ids.numpy(),
        "encoder_hidden_states": span_hidden.numpy(),
        "encoder_attention_mask": span_mask.numpy(),
    })[0]
    dec_err = float(np.abs(pt_logits.numpy() - on_logits).max())
    dec_argmax_match = bool((pt_logits.argmax(-1).numpy() == on_logits.argmax(-1)).all())

    print("\n=== GATE A (fp32 parity) ===")
    print(f"encoder hidden max|err| = {enc_h_err:.3e}")
    print(f"encoder tag    max|err| = {enc_tag_err:.3e}  argmax_match={tag_argmax_match}")
    print(f"decoder logits max|err| = {dec_err:.3e}  argmax_match={dec_argmax_match}")
    ok = enc_h_err < 1e-3 and dec_err < 1e-3 and tag_argmax_match and dec_argmax_match
    print("GATE A:", "PASS" if ok else "FAIL")

    for f in ("encoder.onnx", "decoder.onnx"):
        p = os.path.join(OUT, f)
        print(f"  {f}: {os.path.getsize(p)//1024//1024} MB")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
