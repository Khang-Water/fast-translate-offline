"""
End-to-end parity: ONNX (encoder+decoder) vs PyTorch reference, on real
sentences of varying length. This is the true gate — it exercises the dynamic
decoder length the TracerWarning warned about. Also the executable spec for the
Kotlin SpokenNormVi port.

Run after export_onnx.py. Pass `--int8` to test the quantized graphs.
"""
import os
import sys
import numpy as np
import onnxruntime as ort

import model_handling
import ref_infer  # reuse tokenizer + PyTorch reference

HERE = os.path.dirname(os.path.abspath(__file__))
ONNX_OUT = os.path.join(HERE, "onnx-out")
BOS, PAD, EOS = 0, 1, 2


class OnnxSpokenNorm:
    def __init__(self, enc_path, dec_path, tok):
        self.enc = ort.InferenceSession(enc_path, providers=["CPUExecutionProvider"])
        self.dec = ort.InferenceSession(dec_path, providers=["CPUExecutionProvider"])
        self.tok = tok

    def _encode(self, input_ids, attn):
        h, tag = self.enc.run(None, {
            "input_ids": input_ids.astype(np.int64),
            "attention_mask": attn.astype(np.int64),
        })
        return h, tag

    def _decode_span(self, span_hidden, max_len=64, no_repeat=3):
        enc_mask = np.ones((1, span_hidden.shape[1]), dtype=np.int64)
        dec_ids = [BOS]
        out = []
        for _ in range(max_len):
            logits = self.dec.run(None, {
                "decoder_input_ids": np.array([dec_ids], dtype=np.int64),
                "encoder_hidden_states": span_hidden,
                "encoder_attention_mask": enc_mask,
            })[0]
            last = logits[0, -1].copy()
            for b in ref_infer._banned_by_ngram(dec_ids, no_repeat):
                last[b] = -np.inf
            nxt = int(last.argmax())
            if nxt == EOS:
                break
            out.append(nxt)
            dec_ids.append(nxt)
        return out

    def normalize(self, text):
        e = self.tok([text])
        input_ids = np.array(e["input_ids"], dtype=np.int64)
        attn = np.array(e["attention_mask"], dtype=np.int64)
        h, tag = self._encode(input_ids, attn)
        tags = tag[0].argmax(-1).tolist()
        pieces = self.tok.convert_ids_to_tokens(input_ids[0].tolist())
        spans = ref_infer.group_spans(tags)
        span_start = {s: en for (s, en) in spans}
        out_pieces = []
        i, L = 0, len(pieces)
        while i < L:
            if pieces[i] in ("<s>", "</s>"):
                i += 1
                continue
            if i in span_start:
                en = span_start[i]
                sh = np.ascontiguousarray(h[:, i:en, :])
                ids = self._decode_span(sh)
                out_pieces.append(("norm", self.tok.sp_model.DecodePieces(self.tok.convert_ids_to_tokens(ids))))
                i = en
            else:
                out_pieces.append(("lit", pieces[i]))
                i += 1
        res, lit = [], []
        for kind, val in out_pieces:
            if kind == "lit":
                lit.append(val)
            else:
                if lit:
                    res.append(self.tok.sp_model.DecodePieces(lit)); lit = []
                res.append(val)
        if lit:
            res.append(self.tok.sp_model.DecodePieces(lit))
        return " ".join(p for p in res if p != "")


def main():
    model_dir = sys.argv[1] if len(sys.argv) > 1 else ONNX_OUT
    enc = os.path.join(model_dir, "encoder.onnx")
    dec = os.path.join(model_dir, "decoder.onnx")
    print("model dir:", model_dir)
    tok, model = ref_infer.load()
    onnx_norm = OnnxSpokenNorm(enc, dec, tok)

    fails = 0
    for t in ref_infer.TESTS:
        pt = ref_infer.normalize(tok, model, t)
        on = onnx_norm.normalize(t)
        ok = pt == on
        fails += 0 if ok else 1
        print(f"[{'OK ' if ok else 'DIFF'}] {t}")
        print(f"      pt  : {pt!r}")
        print(f"      onnx: {on!r}")
    print("\nE2E PARITY:", "PASS" if fails == 0 else f"FAIL ({fails} diffs)")
    sys.exit(0 if fails == 0 else 1)


if __name__ == "__main__":
    main()
