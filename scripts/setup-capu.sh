#!/usr/bin/env bash
# Install pinned Vietnamese ViBERT capitalization/punctuation model for offline use.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ASSET_DIR="$ROOT_DIR/app/src/main/assets/models/punctuation/vi"
REPO="welcomyou/vibert-capu-onnx"
REVISION="a7754d037f4a9e29f7f3224f27acb60149eab874"
MARKER="$ASSET_DIR/.source-revision"
EXPECTED="$REPO@$REVISION"

download() {
    local remote="$1" out="$2" tmp="${2}.part"
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar \
        "https://huggingface.co/$REPO/resolve/$REVISION/$remote?download=true" -o "$tmp"
    test -s "$tmp"
    mv "$tmp" "$out"
}

mkdir -p "$ASSET_DIR"
if [[ -s "$ASSET_DIR/vibert-capu.int8.onnx" && -s "$ASSET_DIR/vocab.txt" && \
      -s "$ASSET_DIR/labels.txt" && -s "$ASSET_DIR/verb-form-vocab.txt" && \
      -f "$MARKER" && "$(cat "$MARKER")" == "$EXPECTED" ]]; then
    echo "exists: Vietnamese CAPU ($REVISION)"
    exit 0
fi

echo "install: Vietnamese CAPU ($REVISION)"
download "vibert-capu.int8.onnx" "$ASSET_DIR/vibert-capu.int8.onnx"
download "vocab.txt" "$ASSET_DIR/vocab.txt"
download "vocabulary/labels.txt" "$ASSET_DIR/labels.txt"
download "verb-form-vocab.txt" "$ASSET_DIR/verb-form-vocab.txt"
printf '%s\n' "$EXPECTED" > "$MARKER"
echo "Vietnamese CAPU ready in $ASSET_DIR"
