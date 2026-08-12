#!/usr/bin/env python3
"""Export exact Marian source-SentencePiece assets and Kotlin parity fixtures."""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import sentencepiece as spm
from huggingface_hub import snapshot_download
from transformers import AutoTokenizer

PROJECT_ROOT = Path(__file__).resolve().parent.parent
ASSETS_ROOT = PROJECT_ROOT / "app/src/main/assets/models/mt"
FIXTURES_ROOT = PROJECT_ROOT / "app/src/test/resources/mt_tokenizer"

MODELS = {
    "en_vi": (
        "datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT",
        "ba2d652995ef30d18d2f27c29ac682c7fe55c0e9",
    ),
    "vi_en": (
        "Helsinki-NLP/opus-mt-vi-en",
        "c8d2853e77f5fae31124d993e0b35176b1c8914e",
    ),
    "en_zh": (
        "rickltt/opus_mt_en_zh_AIchallenger",
        "2fd497cdd91a65a560da7474429dadf5d945077a",
    ),
    "zh_en": (
        "Helsinki-NLP/opus-mt-zh-en",
        "cf109095479db38d6df799875e34039d4938aaa6",
    ),
}

FIXTURES = (
    "tôi có hai mươi ba người",
    "Xin chào, Đà Nẵng!",
    "TÔI MUỐN ĐẶT MỘT PHÒNG",
    "giá một triệu hai trăm nghìn đồng",
    "email test@example.com nhé",
    "COVID‑19 １２３",
    "Tôi muốn đặt phòng",
    "giá 1 000 đồng",
    "ﬁle № ①",
    "đường phố",
    "café Saigon 2026!",
    "  nhiều    khoảng   trắng  ",
    "hello, how are you?",
    "What's the price of room 402?",
    "你好，世界！",
    "我想预订一个房间。",
    "🫠🧑🏽‍💻",
)


def export_one(name: str, model_id: str, revision: str) -> None:
    snapshot = Path(
        snapshot_download(
            model_id,
            revision=revision,
            allow_patterns=(
                "source.spm",
                "target.spm",
                "vocab.json",
                "tokenizer_config.json",
                "special_tokens_map.json",
                "config.json",
            ),
        )
    )
    source_spm = snapshot / "source.spm"
    vocab = json.loads((snapshot / "vocab.json").read_text(encoding="utf-8"))
    processor = spm.SentencePieceProcessor(model_file=str(source_spm))
    tokenizer = AutoTokenizer.from_pretrained(model_id, revision=revision)

    out_dir = ASSETS_ROOT / name
    out_dir.mkdir(parents=True, exist_ok=True)
    out = out_dir / "source_spm.tsv"
    with out.open("w", encoding="utf-8") as stream:
        for index in range(processor.get_piece_size()):
            piece = processor.id_to_piece(index)
            model_id_value = vocab.get(piece, vocab["<unk>"])
            stream.write(f"{piece}\t{processor.get_score(index):.9g}\t{model_id_value}\n")

    FIXTURES_ROOT.mkdir(parents=True, exist_ok=True)
    fixture_path = FIXTURES_ROOT / f"{name}.tsv"
    with fixture_path.open("w", encoding="utf-8") as stream:
        for text in FIXTURES:
            ids = tokenizer(text, add_special_tokens=True)["input_ids"]
            stream.write(f"{text}\t{' '.join(map(str, ids))}\n")

    print(f"wrote {out} ({processor.get_piece_size()} pieces)")
    print(f"wrote {fixture_path} ({len(FIXTURES)} fixtures)")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--only", help="comma-separated model dirs")
    args = parser.parse_args()
    selected = set(args.only.split(",")) if args.only else set(MODELS)
    unknown = selected - MODELS.keys()
    if unknown:
        parser.error(f"unknown model dirs: {', '.join(sorted(unknown))}")
    for name in MODELS:
        if name in selected:
            export_one(name, *MODELS[name])


if __name__ == "__main__":
    main()
