#!/usr/bin/env python3
"""Export the 4 Marian MT models to int8 ONNX for on-device (Android) inference.

Layout produced (consumed by OnnxTranslator.kt):
    app/src/main/assets/models/mt/<dir>/
        encoder_model.onnx   # int8 dynamic-quantized
        decoder_model.onnx   # int8 dynamic-quantized, NO past-KV (greedy re-feeds full seq)
        vocab.json           # MarianTokenizer token->id
        config.json          # decoder_start_token_id, eos_token_id, prefix

Tensor names match what the Kotlin engine feeds:
    encoder in : input_ids, attention_mask          -> out[0] = last_hidden_state
    decoder in : input_ids, encoder_attention_mask,
                 encoder_hidden_states               -> out[0] = logits

Deps: torch, transformers, optimum[onnxruntime], sentencepiece, onnx, onnxruntime.

Usage:
    python scripts/export-mt-onnx.py            # export all, skip dirs already complete
    python scripts/export-mt-onnx.py --force    # re-export everything
    python scripts/export-mt-onnx.py --no-quant # keep fp32 (debug)
"""
from __future__ import annotations

import argparse
import json
import shutil
import sys
import tempfile
from pathlib import Path

# (huggingface_id, asset_dir, target_prefix)
# All four are single language-pair Marian models -> no target-lang prefix token.
MODELS = [
    # en_vi: finetuned PhoMT — rõ hơn base (số đúng, casing-robust với ASR chữ thường).
    # vi_en: base — base xuất "▁can"/"▁$1" gộp (sửa "ca n't"/"$ 7"); finetuned thì tách rời.
    ("datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT", "en_vi", ""),
    ("Helsinki-NLP/opus-mt-vi-en", "vi_en", ""),
    ("rickltt/opus_mt_en_zh_AIchallenger", "en_zh", ""),
    ("Helsinki-NLP/opus-mt-zh-en", "zh_en", ""),
]

REQUIRED = ("encoder_model.onnx", "decoder_model.onnx", "vocab.json", "config.json")

# An int8 Marian encoder/decoder is several MB; anything tiny is a truncated/aborted export.
MIN_ONNX_BYTES = 256 * 1024

PROJECT_ROOT = Path(__file__).resolve().parent.parent
ASSETS_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets" / "models" / "mt"


def _check_deps() -> None:
    missing = []
    for mod in ("torch", "transformers", "optimum", "onnx", "onnxruntime"):
        try:
            __import__(mod)
        except ImportError:
            missing.append(mod)
    if missing:
        sys.exit(
            "Missing deps: " + ", ".join(missing) + "\n"
            "Install:  pip install torch transformers 'optimum[onnxruntime]' "
            "sentencepiece onnx onnxruntime"
        )


def _quantize(src: Path) -> None:
    """int8 dynamic quantization in-place (weights only -> small + fast on ARM)."""
    from onnxruntime.quantization import QuantType, quantize_dynamic

    tmp = src.with_suffix(".q.onnx")
    quantize_dynamic(
        model_input=str(src),
        model_output=str(tmp),
        weight_type=QuantType.QInt8,
        per_channel=True,
    )
    tmp.replace(src)


def _write_config(model_config, out_dir: Path, prefix: str) -> None:
    pad = getattr(model_config, "pad_token_id", 0) or 0
    start = getattr(model_config, "decoder_start_token_id", None)
    if start is None:
        start = pad
    eos = getattr(model_config, "eos_token_id", 0) or 0
    cfg = {
        "decoder_start_token_id": int(start),
        "eos_token_id": int(eos),
        "prefix": prefix,
    }
    (out_dir / "config.json").write_text(
        json.dumps(cfg, ensure_ascii=False, indent=2), encoding="utf-8"
    )


def _dir_is_valid(out_dir: Path) -> bool:
    """A dir counts as 'already complete' only if every required file exists AND looks usable.

    Guards against a half-written / truncated / corrupt export being silently skipped on the
    next `setup` run (the failure mode behind "git pull + setup, en_vi still wrong"). A plain
    presence+nonzero check passed for partial downloads; this also validates onnx size and that
    vocab/config actually parse, so a broken dir re-exports instead of persisting.
    """
    for f in REQUIRED:
        p = out_dir / f
        if not p.exists() or p.stat().st_size == 0:
            return False
    for f in ("encoder_model.onnx", "decoder_model.onnx"):
        if (out_dir / f).stat().st_size < MIN_ONNX_BYTES:
            print(f"[stale] {out_dir.name}/{f} only {(out_dir / f).stat().st_size} bytes -> re-export")
            return False
    try:
        vocab = json.loads((out_dir / "vocab.json").read_text(encoding="utf-8"))
        cfg = json.loads((out_dir / "config.json").read_text(encoding="utf-8"))
    except (ValueError, OSError) as e:
        print(f"[stale] {out_dir.name}: vocab/config unreadable ({e}) -> re-export")
        return False
    if not isinstance(vocab, dict) or not vocab:
        print(f"[stale] {out_dir.name}: empty/invalid vocab.json -> re-export")
        return False
    if "decoder_start_token_id" not in cfg or "eos_token_id" not in cfg:
        print(f"[stale] {out_dir.name}: config.json missing token ids -> re-export")
        return False
    return True


def export_one(model_id: str, dir_name: str, prefix: str, quant: bool, force: bool) -> None:
    from optimum.onnxruntime import ORTModelForSeq2SeqLM
    from transformers import AutoTokenizer

    out_dir = ASSETS_DIR / dir_name
    if not force and _dir_is_valid(out_dir):
        print(f"[skip] {dir_name}: already complete")
        return

    print(f"[export] {dir_name} <- {model_id}")
    out_dir.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        # use_cache=False => emits encoder_model.onnx + decoder_model.onnx (no past-KV),
        # matching the greedy full-resequence loop in OnnxTranslator.
        model = ORTModelForSeq2SeqLM.from_pretrained(model_id, export=True, use_cache=False)
        model.save_pretrained(tmp_path)
        tokenizer = AutoTokenizer.from_pretrained(model_id)
        tokenizer.save_pretrained(tmp_path)

        for fname in ("encoder_model.onnx", "decoder_model.onnx"):
            src = tmp_path / fname
            if not src.exists():
                sys.exit(f"ERROR: optimum did not produce {fname} for {model_id}")
            shutil.copy2(src, out_dir / fname)

        vocab = tmp_path / "vocab.json"
        if not vocab.exists():
            sys.exit(f"ERROR: no vocab.json from tokenizer for {model_id}")
        shutil.copy2(vocab, out_dir / "vocab.json")

        _write_config(model.config, out_dir, prefix)

    if quant:
        for fname in ("encoder_model.onnx", "decoder_model.onnx"):
            print(f"        quantize int8: {dir_name}/{fname}")
            _quantize(out_dir / fname)

    sizes = {f: (out_dir / f).stat().st_size // 1024 for f in REQUIRED}
    print(f"[done] {dir_name}: " + ", ".join(f"{k}={v}KB" for k, v in sizes.items()))


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--force", action="store_true", help="re-export even if dir is complete")
    ap.add_argument("--no-quant", action="store_true", help="keep fp32 (no int8 quantization)")
    ap.add_argument("--only", help="comma-separated dir names to export (e.g. en_zh,zh_en)")
    args = ap.parse_args()

    _check_deps()
    targets = MODELS
    if args.only:
        wanted = {x.strip() for x in args.only.split(",")}
        targets = [m for m in MODELS if m[1] in wanted]
        if not targets:
            sys.exit(f"--only matched nothing. Valid: {[m[1] for m in MODELS]}")

    for model_id, dir_name, prefix in targets:
        export_one(model_id, dir_name, prefix, quant=not args.no_quant, force=args.force)

    print("\nAll done. Assets in:", ASSETS_DIR)


if __name__ == "__main__":
    main()
