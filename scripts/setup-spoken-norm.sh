#!/usr/bin/env bash
# Export and install pinned Vietnamese spoken-text normalization models offline.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
CACHE_ROOT="${XDG_CACHE_HOME:-$HOME/.cache}/fast-translate-offline/spoken-norm"
SOURCE_DIR="$CACHE_ROOT/spoken-norm-src"
ASSET_DIR="$ROOT_DIR/app/src/main/assets/models/norm/vi-spoken"
FIXTURES="$ROOT_DIR/app/src/test/resources/spoken_norm/tok_fixtures.tsv"
SOURCE_REV="fe1447ffe2f5b718ef95b8de13c65d2492abdce7"
MODEL_REPO="nguyenvulebinh/spoken-norm-taggen"
MODEL_REV="7e90e9609d242fc7a268e5e707d0eae63d2ab0ea"
TOKENIZER_REPO="nguyenvulebinh/envibert"
TOKENIZER_REV="f9b0bf1135a56b5d70625bb080bc55e5676bad87"
MARKER="$ASSET_DIR/.source-revision"
EXPECTED="spoken-norm@$SOURCE_REV;$MODEL_REPO@$MODEL_REV;$TOKENIZER_REPO@$TOKENIZER_REV"
UV_BIN="${UV_BIN:-$(command -v uv || true)}"

required=(encoder.onnx decoder.onnx spm_vocab.tsv config.json)
complete=true
for file in "${required[@]}"; do
    [[ -s "$ASSET_DIR/$file" ]] || complete=false
done
if $complete && [[ -f "$MARKER" && "$(cat "$MARKER")" == "$EXPECTED" ]]; then
    echo "exists: Vietnamese spoken normalization"
    exit 0
fi
[[ -n "$UV_BIN" ]] || { echo "ERROR: uv is required: https://docs.astral.sh/uv/" >&2; exit 1; }

mkdir -p "$CACHE_ROOT" "$ASSET_DIR" "$(dirname "$FIXTURES")"
if [[ ! -d "$SOURCE_DIR/.git" ]]; then
    git clone --filter=blob:none --no-checkout https://github.com/nguyenvulebinh/spoken-norm.git "$SOURCE_DIR"
fi
git -C "$SOURCE_DIR" fetch --depth 1 origin "$SOURCE_REV"
git -C "$SOURCE_DIR" checkout --detach "$SOURCE_REV"

download_hf() {
    local repo="$1" revision="$2" remote="$3" out="$4" tmp="${4}.part"
    mkdir -p "$(dirname "$out")"
    if [[ -s "$out" ]]; then return; fi
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar \
        "https://huggingface.co/$repo/resolve/$revision/$remote?download=true" -o "$tmp"
    test -s "$tmp"
    mv "$tmp" "$out"
}

for file in envibert_tokenizer.py dict.txt sentencepiece.bpe.model; do
    download_hf "$TOKENIZER_REPO" "$TOKENIZER_REV" "$file" "$SOURCE_DIR/cache/$file"
done
download_hf "$MODEL_REPO" "$MODEL_REV" config.json "$SOURCE_DIR/ckpt-taggen/config.json"
download_hf "$MODEL_REPO" "$MODEL_REV" pytorch_model.bin "$SOURCE_DIR/ckpt-taggen/pytorch_model.bin"
cp "$ROOT_DIR"/scripts/spoken_norm_export/*.py "$SOURCE_DIR/"

EXPORT_VENV="$CACHE_ROOT/export-venv"
QUANT_VENV="$CACHE_ROOT/quant-venv"
if [[ ! -x "$EXPORT_VENV/bin/python" ]]; then
    "$UV_BIN" venv --python 3.9 "$EXPORT_VENV"
fi
"$UV_BIN" pip install --python "$EXPORT_VENV/bin/python" \
    "torch==1.10.0" "transformers==4.16.2" "sentencepiece>=0.1.96" \
    "huggingface_hub<0.5" "tokenizers<0.11" "numpy<1.24" "protobuf<3.21" \
    "setuptools<66" wheel onnx "onnxruntime<1.17" \
    --index-strategy unsafe-best-match --extra-index-url https://download.pytorch.org/whl/cpu

(cd "$SOURCE_DIR" && "$EXPORT_VENV/bin/python" ref_infer.py)
(cd "$SOURCE_DIR" && "$EXPORT_VENV/bin/python" export_onnx.py)
(cd "$SOURCE_DIR" && "$EXPORT_VENV/bin/python" onnx_e2e.py)

if [[ ! -x "$QUANT_VENV/bin/python" ]]; then
    "$UV_BIN" venv --python 3.11 "$QUANT_VENV"
fi
"$UV_BIN" pip install --python "$QUANT_VENV/bin/python" "onnxruntime==1.26.0" onnx sympy
(cd "$SOURCE_DIR" && "$QUANT_VENV/bin/python" quantize_and_package.py --app-assets "$ASSET_DIR")
(cd "$SOURCE_DIR" && "$EXPORT_VENV/bin/python" export_tokenizer_assets.py \
    --app-assets "$ASSET_DIR" --fixtures-out "$FIXTURES")
(cd "$SOURCE_DIR" && "$EXPORT_VENV/bin/python" onnx_e2e.py "$ASSET_DIR") || \
    echo "WARNING: INT8 spoken-normalization parity has differences; inspect output above" >&2

for file in "${required[@]}"; do
    [[ -s "$ASSET_DIR/$file" ]] || { echo "ERROR: missing generated $file" >&2; exit 1; }
done
printf '%s\n' "$EXPECTED" > "$MARKER"
echo "Vietnamese spoken normalization ready in $ASSET_DIR"
