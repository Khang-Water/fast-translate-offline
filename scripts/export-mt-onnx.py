#!/usr/bin/env python3
"""Export the 4 Marian MT models to int8 ONNX for on-device (Android) inference.

Layout produced (consumed by OnnxTranslator.kt):
    app/src/main/assets/models/mt/<dir>/
        encoder_model.onnx   # int8 dynamic-quantized
        decoder_model.onnx   # int8 dynamic-quantized, NO past-KV (production default)
        vocab.json           # MarianTokenizer token->id
        source_spm.tsv       # exact source SentencePiece pieces/scores/model ids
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
    python scripts/export-mt-onnx.py --kv-cache --only vi_en  # benchmark artifact in build/
"""
from __future__ import annotations

import argparse
import json
import shutil
import sys
import tempfile
from pathlib import Path

# (huggingface_id, revision, asset_dir, target_prefix)
# All four are single language-pair Marian models -> no target-lang prefix token.
MODELS = [
    # en_vi: finetuned PhoMT — rõ hơn base (số đúng, casing-robust với ASR chữ thường).
    # vi_en: base OPUS-MT — PhoMT fine-tune hallucinates common VI health phrases.
    (
        "datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT",
        "ba2d652995ef30d18d2f27c29ac682c7fe55c0e9",
        "en_vi",
        "",
    ),
    (
        "Helsinki-NLP/opus-mt-vi-en",
        "c8d2853e77f5fae31124d993e0b35176b1c8914e",
        "vi_en",
        "",
    ),
    (
        "rickltt/opus_mt_en_zh_AIchallenger",
        "2fd497cdd91a65a560da7474429dadf5d945077a",
        "en_zh",
        "",
    ),
    (
        "Helsinki-NLP/opus-mt-zh-en",
        "cf109095479db38d6df799875e34039d4938aaa6",
        "zh_en",
        "",
    ),
]

REQUIRED = (
    "encoder_model.onnx",
    "decoder_model.onnx",
    "vocab.json",
    "source_spm.tsv",
    "config.json",
)

# An int8 Marian encoder/decoder is several MB; anything tiny is a truncated/aborted export.
MIN_ONNX_BYTES = 256 * 1024

# ponytail: one sensitive VI->EN encoder projection stays fp32; replace this exclusion
# with calibrated static/QAT int8 when corpus quality matches fp32 without it.
VI_EN_ENCODER_FP32_NODES = ("/layers.0/self_attn/k_proj/MatMul",)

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


def _quantize(
    src: Path,
    enable_subgraphs: bool = False,
    nodes_to_exclude: tuple[str, ...] = (),
) -> None:
    """int8 dynamic quantization in-place (weights only -> small + fast on ARM)."""
    from onnxruntime.quantization import QuantType, quantize_dynamic

    if nodes_to_exclude:
        import onnx

        node_names = {node.name for node in onnx.load(src, load_external_data=False).graph.node}
        missing = set(nodes_to_exclude) - node_names
        if missing:
            raise RuntimeError(
                f"quantization exclusions missing from {src.name}: {sorted(missing)}"
            )

    tmp = src.with_suffix(".q.onnx")
    quantize_dynamic(
        model_input=str(src),
        model_output=str(tmp),
        weight_type=QuantType.QInt8,
        per_channel=True,
        nodes_to_exclude=list(nodes_to_exclude),
        extra_options={"EnableSubgraph": True} if enable_subgraphs else {},
    )
    tmp.replace(src)


def _write_config(model_config, out_dir: Path, prefix: str, kv_cache: bool = False) -> None:
    pad = getattr(model_config, "pad_token_id", 0) or 0
    start = getattr(model_config, "decoder_start_token_id", None)
    if start is None:
        start = pad
    eos = getattr(model_config, "eos_token_id", 0) or 0
    cfg = {
        "decoder_start_token_id": int(start),
        "eos_token_id": int(eos),
        "prefix": prefix,
        "kv_cache": kv_cache,
    }
    (out_dir / "config.json").write_text(
        json.dumps(cfg, ensure_ascii=False, indent=2), encoding="utf-8"
    )


def _write_source_tokenizer(source_spm: Path, vocab_path: Path, output: Path) -> None:
    import sentencepiece as spm

    vocab = json.loads(vocab_path.read_text(encoding="utf-8"))
    processor = spm.SentencePieceProcessor(model_file=str(source_spm))
    with output.open("w", encoding="utf-8") as stream:
        for index in range(processor.get_piece_size()):
            piece = processor.id_to_piece(index)
            stream.write(
                f"{piece}\t{processor.get_score(index):.9g}\t"
                f"{vocab.get(piece, vocab['<unk>'])}\n"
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


def _validate_onnx(path: Path, kv_cache: bool) -> None:
    import onnx

    model = onnx.load(path, load_external_data=False)
    onnx.checker.check_model(model)
    inputs = {item.name for item in model.graph.input}
    if kv_cache and not any("past_key_values" in name for name in inputs):
        sys.exit(f"ERROR: {path} has no past_key_values inputs")


def export_one(
    model_id: str,
    revision: str | None,
    dir_name: str,
    prefix: str,
    quant: bool,
    force: bool,
    kv_cache: bool,
    output_root: Path,
) -> None:
    from optimum.onnxruntime import ORTModelForSeq2SeqLM
    from transformers import AutoTokenizer

    out_dir = output_root / dir_name
    if not force and _dir_is_valid(out_dir):
        print(f"[skip] {dir_name}: already complete")
        return

    print(f"[export] {dir_name} <- {model_id}")
    out_dir.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        model = ORTModelForSeq2SeqLM.from_pretrained(
            model_id,
            revision=revision,
            export=True,
            use_cache=kv_cache,
            use_merged=kv_cache,
        )
        model.save_pretrained(tmp_path)
        tokenizer = AutoTokenizer.from_pretrained(model_id, revision=revision)
        tokenizer.save_pretrained(tmp_path)

        decoder_source = "decoder_model_merged.onnx" if kv_cache else "decoder_model.onnx"
        for fname, source_name in (
            ("encoder_model.onnx", "encoder_model.onnx"),
            ("decoder_model.onnx", decoder_source),
        ):
            src = tmp_path / source_name
            if not src.exists():
                sys.exit(f"ERROR: optimum did not produce {fname} for {model_id}")
            shutil.copy2(src, out_dir / fname)

        vocab = tmp_path / "vocab.json"
        if not vocab.exists():
            sys.exit(f"ERROR: no vocab.json from tokenizer for {model_id}")
        shutil.copy2(vocab, out_dir / "vocab.json")
        source_spm = tmp_path / "source.spm"
        if not source_spm.exists():
            sys.exit(f"ERROR: no source.spm from tokenizer for {model_id}")
        _write_source_tokenizer(source_spm, vocab, out_dir / "source_spm.tsv")

        _write_config(model.config, out_dir, prefix, kv_cache)

    if quant:
        for fname in ("encoder_model.onnx", "decoder_model.onnx"):
            print(f"        quantize int8: {dir_name}/{fname}")
            excluded_nodes = (
                VI_EN_ENCODER_FP32_NODES
                if dir_name == "vi_en" and fname == "encoder_model.onnx"
                else ()
            )
            _quantize(
                out_dir / fname,
                enable_subgraphs=kv_cache and fname == "decoder_model.onnx",
                nodes_to_exclude=excluded_nodes,
            )

    _validate_onnx(out_dir / "encoder_model.onnx", kv_cache=False)
    _validate_onnx(out_dir / "decoder_model.onnx", kv_cache=kv_cache)

    sizes = {f: (out_dir / f).stat().st_size // 1024 for f in REQUIRED}
    print(f"[done] {dir_name}: " + ", ".join(f"{k}={v}KB" for k, v in sizes.items()))


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--force", action="store_true", help="re-export even if dir is complete")
    ap.add_argument("--no-quant", action="store_true", help="keep fp32 (no int8 quantization)")
    ap.add_argument("--only", help="comma-separated dir names to export (e.g. en_zh,zh_en)")
    ap.add_argument("--local-vi-en", type=Path, help="local fine-tuned vi_en Hugging Face model")
    ap.add_argument("--output-root", type=Path, help="stage output outside app assets")
    ap.add_argument(
        "--kv-cache",
        action="store_true",
        help="export merged cached decoder for benchmarking; never replaces production assets",
    )
    args = ap.parse_args()

    _check_deps()
    targets = MODELS
    if args.local_vi_en:
        local_model = args.local_vi_en.resolve()
        if not (local_model / "model.safetensors").exists():
            sys.exit(f"--local-vi-en missing model.safetensors: {local_model}")
        targets = [
            (str(local_model), None, item[2], item[3]) if item[2] == "vi_en" else item
            for item in targets
        ]
    if args.only:
        wanted = {x.strip() for x in args.only.split(",")}
        targets = [m for m in targets if m[2] in wanted]
        if not targets:
            sys.exit(f"--only matched nothing. Valid: {[m[2] for m in MODELS]}")

    output_root = (
        args.output_root.resolve()
        if args.output_root
        else PROJECT_ROOT / "build" / "mt-kv-probe"
        if args.kv_cache
        else ASSETS_DIR
    )
    for model_id, revision, dir_name, prefix in targets:
        export_one(
            model_id,
            revision,
            dir_name,
            prefix,
            quant=not args.no_quant,
            force=args.force,
            kv_cache=args.kv_cache,
            output_root=output_root,
        )

    print("\nAll done. Assets in:", output_root)
    if args.kv_cache:
        print("Benchmark only. Adopt only if Android p95 improves >=15%, quality loss <=0.2 BLEU/chrF, and PSS grows <=5%.")


if __name__ == "__main__":
    main()
