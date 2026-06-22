#!/usr/bin/env python3
"""Compare current app EN->VI ONNX asset against its HF model.

This checks export/runtime parity for the Android asset model. It does not compare
base OPUS because base ONNX is not bundled in app assets.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch
from manual_compare_mt_en_vi import CASES, case_variants
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer


ROOT = Path(__file__).resolve().parent.parent
MT_DIR = ROOT / "app/src/main/assets/models/mt/en_vi"
HF_ID = "datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT"


class AppTokenizer:
    def __init__(self, model_dir: Path) -> None:
        vocab_path = model_dir / "vocab.json"
        config_path = model_dir / "config.json"
        self.vocab = json.loads(vocab_path.read_text(encoding="utf-8"))
        self.inv_vocab = {int(v): k for k, v in self.vocab.items()}
        config = json.loads(config_path.read_text(encoding="utf-8"))
        self.prefix = config.get("prefix", "")
        self.decoder_start_token_id = int(config.get("decoder_start_token_id", 0))
        self.eos_token_id = int(config.get("eos_token_id", 0))
        self.unk_token_id = int(self.vocab.get("<unk>", 1))

    def encode(self, text: str) -> np.ndarray:
        input_text = self.prefix + text
        ids: list[int] = []

        if input_text.startswith(">>"):
            end_idx = input_text.find("<<")
            if end_idx != -1:
                tag = input_text[: end_idx + 2]
                if tag in self.vocab:
                    ids.append(int(self.vocab[tag]))
                    input_text = input_text[end_idx + 2 :].lstrip()

        normalized = input_text.replace(" ", "\u2581")
        final_input = normalized if normalized.startswith("\u2581") else "\u2581" + normalized

        pos = 0
        while pos < len(final_input):
            found = False
            max_len = min(len(final_input) - pos, 32)
            for length in range(max_len, 0, -1):
                sub = final_input[pos : pos + length]
                if sub in self.vocab:
                    ids.append(int(self.vocab[sub]))
                    pos += length
                    found = True
                    break
            if not found:
                ids.append(self.unk_token_id)
                pos += 1

        ids.append(self.eos_token_id)
        return np.asarray([ids], dtype=np.int64)

    def decode(self, ids: list[int]) -> str:
        pieces: list[str] = []
        for token_id in ids:
            if token_id == self.eos_token_id:
                break
            token = self.inv_vocab.get(int(token_id), "")
            if token in {"<pad>", "<unk>", "</s>"}:
                continue
            pieces.append(token)
        return "".join(pieces).replace("\u2581", " ").strip()


class OnnxTranslator:
    def __init__(self, model_dir: Path) -> None:
        self.tokenizer = AppTokenizer(model_dir)
        providers = ["CPUExecutionProvider"]
        self.encoder = ort.InferenceSession(str(model_dir / "encoder_model.onnx"), providers=providers)
        self.decoder = ort.InferenceSession(str(model_dir / "decoder_model.onnx"), providers=providers)

    def translate(self, text: str, max_len: int = 128) -> str:
        input_ids = self.tokenizer.encode(text.strip())
        attention_mask = np.ones_like(input_ids, dtype=np.int64)
        encoder_hidden = self.encoder.run(
            None,
            {
                "input_ids": input_ids,
                "attention_mask": attention_mask,
            },
        )[0]

        generated = [self.tokenizer.decoder_start_token_id]
        for _ in range(max_len):
            decoder_ids = np.asarray([generated], dtype=np.int64)
            logits = self.decoder.run(
                None,
                {
                    "encoder_attention_mask": attention_mask,
                    "input_ids": decoder_ids,
                    "encoder_hidden_states": encoder_hidden,
                },
            )[0]
            next_id = int(np.argmax(logits[0, -1]))
            if next_id == self.tokenizer.eos_token_id:
                break
            generated.append(next_id)

        return self.tokenizer.decode(generated[1:])


def hf_translate(tokenizer, model, text: str) -> str:
    inputs = tokenizer(text, return_tensors="pt")
    with torch.inference_mode():
        output = model.generate(
            **inputs,
            max_new_tokens=128,
            num_beams=1,
            do_sample=False,
        )
    return tokenizer.decode(output[0], skip_special_tokens=True)


def run() -> list[dict[str, str]]:
    onnx_translator = OnnxTranslator(MT_DIR)
    hf_tokenizer = AutoTokenizer.from_pretrained(HF_ID, local_files_only=True)
    hf_model = AutoModelForSeq2SeqLM.from_pretrained(HF_ID, local_files_only=True)
    hf_model.eval()

    rows = []
    row_index = 1
    for case in CASES:
        for variant, input_text in case_variants(case):
            onnx_text = onnx_translator.translate(input_text)
            hf_text = hf_translate(hf_tokenizer, hf_model, input_text)
            rows.append(
                {
                    "index": row_index,
                    "category": case.category,
                    "variant": variant,
                    "input_text": input_text,
                    "onnx_int8_greedy": onnx_text,
                    "hf_greedy": hf_text,
                    "exact_match": onnx_text == hf_text,
                }
            )
            row_index += 1
    return rows


def write_markdown(rows: list[dict[str, str]], path: Path) -> None:
    lines = [
        "# EN->VI ONNX Int8 Parity Probe",
        "",
        "| # | Category | Variant | Input | ONNX int8 greedy | HF greedy | Exact |",
        "|---:|---|---|---|---|---|---|",
    ]
    for row in rows:
        lines.append(
            "| {index} | {category} | {variant} | {input_text} | {onnx_int8_greedy} | {hf_greedy} | {exact_match} |".format(
                **row
            )
        )
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--jsonl-out", type=Path)
    parser.add_argument("--md-out", type=Path)
    args = parser.parse_args()

    rows = run()
    if args.jsonl_out:
        args.jsonl_out.parent.mkdir(parents=True, exist_ok=True)
        args.jsonl_out.write_text(
            "\n".join(json.dumps(row, ensure_ascii=False) for row in rows) + "\n",
            encoding="utf-8",
        )
    if args.md_out:
        args.md_out.parent.mkdir(parents=True, exist_ok=True)
        write_markdown(rows, args.md_out)

    matches = sum(1 for row in rows if row["exact_match"])
    print(f"rows={len(rows)} exact_matches={matches}")
    for row in rows:
        print(json.dumps(row, ensure_ascii=False))


if __name__ == "__main__":
    main()
