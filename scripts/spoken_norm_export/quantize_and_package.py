"""
Stage 0c: int8 dynamic-quantize encoder.onnx + decoder.onnx (mirrors
scripts/export-mt-onnx.py _quantize), report sizes (Gate B), and stage assets
into the app at assets/models/norm/vi-spoken/.

Assets shipped: encoder.onnx, decoder.onnx (int8), spm_vocab.tsv, config.json.
"""
from __future__ import annotations

import argparse
import json
import shutil
from pathlib import Path

from onnxruntime.quantization import QuantType, quantize_dynamic

HERE = Path(__file__).resolve().parent
ONNX_OUT = HERE / "onnx-out"
CACHE = HERE / "cache"

BOS, PAD, EOS, UNK = 0, 1, 2, 3


def quantize(path: Path) -> None:
    tmp = path.with_suffix(".q.onnx")
    quantize_dynamic(
        model_input=path,
        model_output=tmp,
        weight_type=QuantType.QInt8,
        per_channel=True,
    )
    tmp.replace(path)


def mb(path: Path) -> float:
    return path.stat().st_size / 1024 / 1024


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-assets", required=True, type=Path)
    args = parser.parse_args()
    app_assets = args.app_assets.resolve()
    app_assets.mkdir(parents=True, exist_ok=True)

    # quantize COPIES in the asset dir; keep onnx-out/ fp32 intact for re-testing.
    enc = app_assets / "encoder.onnx"
    dec = app_assets / "decoder.onnx"
    shutil.copy2(ONNX_OUT / "encoder.onnx", enc)
    shutil.copy2(ONNX_OUT / "decoder.onnx", dec)

    print("pre-quant sizes:  encoder=%.1fMB decoder=%.1fMB" % (mb(enc), mb(dec)))
    quantize(enc)
    quantize(dec)
    print("post-quant sizes: encoder=%.1fMB decoder=%.1fMB" % (mb(enc), mb(dec)))

    cfg = {"bos_token_id": BOS, "pad_token_id": PAD, "eos_token_id": EOS, "unk_token_id": UNK,
           "max_decode_len": 64, "no_repeat_ngram_size": 3}
    with (app_assets / "config.json").open("w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2)

    files = sorted(path for path in app_assets.iterdir() if path.is_file())
    total = sum(mb(path) for path in files)
    print("staged -> %s" % app_assets)
    for path in files:
        print("  %-28s %.1f MB" % (path.name, mb(path)))
    print("TOTAL asset size: %.1f MB (Gate B)" % total)


if __name__ == "__main__":
    main()
