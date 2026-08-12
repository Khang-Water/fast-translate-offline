#!/usr/bin/env bash
# Build the 4 MT models (ONNX, int8) into app/src/main/assets/models/mt/.
# These files are intentionally gitignored because they are large.
#
# Models are exported from HuggingFace via scripts/export-mt-onnx.py (Marian -> ONNX):
#   en_vi  datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT
#   vi_en  Helsinki-NLP/opus-mt-vi-en
#   en_zh  rickltt/opus_mt_en_zh_AIchallenger
#   zh_en  Helsinki-NLP/opus-mt-zh-en
# VI<->ZH is served at runtime by pivoting through English (no direct model).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
ASSETS_DIR="$PROJECT_ROOT/app/src/main/assets/models/mt"
VENV_DIR="${MT_VENV:-$PROJECT_ROOT/.venv-mt}"
EXPORT_PY="$SCRIPT_DIR/export-mt-onnx.py"
TOKENIZER_EXPORT_PY="$SCRIPT_DIR/export-mt-tokenizers.py"

DEPS=(torch transformers "optimum[onnxruntime]" sentencepiece onnx onnxruntime)

# One-time venv with export deps (skipped if already present).
# Prefer uv (self-contained, no system python3-venv needed); fall back to python -m venv.
if [ ! -x "$VENV_DIR/bin/python" ]; then
    echo "Creating MT export venv at $VENV_DIR ..."
    if command -v uv >/dev/null 2>&1; then
        uv venv "$VENV_DIR"
        VIRTUAL_ENV="$VENV_DIR" uv pip install "${DEPS[@]}"
    else
        PY_BIN="${PYTHON:-python3}"
        command -v "$PY_BIN" >/dev/null 2>&1 || { echo "ERROR: need uv or python3." >&2; exit 1; }
        "$PY_BIN" -m venv "$VENV_DIR"
        "$VENV_DIR/bin/pip" install --upgrade pip
        "$VENV_DIR/bin/pip" install "${DEPS[@]}"
    fi
fi

echo "Exporting MT models -> $ASSETS_DIR"
"$VENV_DIR/bin/python" "$EXPORT_PY" "$@"
"$VENV_DIR/bin/python" "$TOKENIZER_EXPORT_PY"

echo ""
echo "MT models ready in $ASSETS_DIR"
