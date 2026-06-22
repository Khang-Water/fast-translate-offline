#!/usr/bin/env python3
"""Diagnose en_vi MT: is the int8 ONNX broken, or is the model itself bad?

Test A: run the shipped int8 encoder/decoder ONNX with the SAME greedy + tokenizer
        logic as OnnxTranslator.kt.
Test B: run the original HF model (fp32) via transformers .generate().
Test C: tokenize with real MarianTokenizer, compare to app greedy tokenizer.
"""
import json, sys
from pathlib import Path
import numpy as np

ROOT = Path(__file__).resolve().parent.parent
MT = ROOT / "app/src/main/assets/models/mt/en_vi"
HF_ID = "Helsinki-NLP/opus-mt-en-vi"
TESTS = ["hello", "Hello.", "how are you", "I love you", "good morning"]


# ---------- app-style tokenizer (mirror SimpleTokenizer in OnnxTranslator.kt) ----------
class AppTok:
    def __init__(self, d: Path):
        self.vocab = json.loads((d / "vocab.json").read_text())
        self.inv = {v: k for k, v in self.vocab.items()}
        cfg = json.loads((d / "config.json").read_text())
        self.start = cfg.get("decoder_start_token_id", 0)
        self.eos = cfg.get("eos_token_id", 0)
        self.prefix = cfg.get("prefix", "")

    def encode(self, text):
        ids, s = [], (self.prefix + text)
        norm = s.replace(" ", "▁")
        if not norm.startswith("▁"):
            norm = "▁" + norm
        i = 0
        while i < len(norm):
            found = False
            for ln in range(min(len(norm) - i, 32), 0, -1):
                sub = norm[i:i + ln]
                if sub in self.vocab:
                    ids.append(self.vocab[sub]); i += ln; found = True; break
            if not found:
                ids.append(1); i += 1
        ids.append(self.eos)
        return ids

    def decode(self, ids):
        out = []
        for i in ids:
            t = self.inv.get(i)
            if t is None or t in ("</s>", "<pad>", "<unk>") or t.startswith(">>"):
                continue
            out.append(t)
        return "".join(out).replace("▁", " ").strip()


def test_a_onnx():
    import onnxruntime as ort
    tok = AppTok(MT)
    enc = ort.InferenceSession(str(MT / "encoder_model.onnx"))
    dec = ort.InferenceSession(str(MT / "decoder_model.onnx"))
    print(f"\n=== TEST A: shipped int8 ONNX (start={tok.start} eos={tok.eos}) ===")
    for text in TESTS:
        ids = tok.encode(text.lower() if text.isupper() else text)
        inp = np.array([ids], dtype=np.int64)
        mask = np.ones_like(inp)
        hidden = enc.run(None, {"input_ids": inp, "attention_mask": mask})[0]
        cur = [tok.start]; out_ids = []
        for _ in range(64):
            logits = dec.run(None, {
                "input_ids": np.array([cur], dtype=np.int64),
                "encoder_attention_mask": mask,
                "encoder_hidden_states": hidden,
            })[0]
            nxt = int(np.argmax(logits[0, -1]))
            if nxt == tok.eos or (nxt == tok.start and len(out_ids) > 0):
                break
            out_ids.append(nxt); cur.append(nxt)
        print(f"  {text!r:18} tok={ids} -> out={out_ids} = {tok.decode(out_ids)!r}")


def test_b_hf():
    from transformers import AutoTokenizer, AutoModelForSeq2SeqLM
    print(f"\n=== TEST B: original HF fp32 ({HF_ID}) ===")
    tk = AutoTokenizer.from_pretrained(HF_ID)
    m = AutoModelForSeq2SeqLM.from_pretrained(HF_ID)
    for text in TESTS:
        enc = tk(text, return_tensors="pt")
        g = m.generate(**enc, max_length=64, num_beams=1)  # greedy, match app
        print(f"  {text!r:18} -> {tk.decode(g[0], skip_special_tokens=True)!r}")
        print(f"  {'':18}    HF tokens: {tk.convert_ids_to_tokens(enc['input_ids'][0])}")


if __name__ == "__main__":
    which = sys.argv[1] if len(sys.argv) > 1 else "ab"
    if "a" in which: test_a_onnx()
    if "b" in which: test_b_hf()
