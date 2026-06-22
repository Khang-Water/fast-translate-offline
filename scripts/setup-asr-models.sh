#!/usr/bin/env bash
# Download production streaming ASR models into app/src/main/assets/models/asr_streaming/.
# These model files are intentionally gitignored because they are large.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ASR_DIR="$ROOT_DIR/app/src/main/assets/models/asr_streaming"
ASR_OFFLINE_DIR="$ROOT_DIR/app/src/main/assets/models/asr_offline"

download_if_missing() {
    local url="$1"
    local out="$2"
    local label
    label="$(basename "$out")"

    mkdir -p "$(dirname "$out")"
    if [ -s "$out" ]; then
        echo "exists: $out"
        return
    fi

    echo "download: $label"
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar "$url" -o "$out"
}

download_hf_file() {
    local repo="$1"
    local file="$2"
    local out="$3"
    download_if_missing "https://huggingface.co/$repo/resolve/main/$file?download=true" "$out"
}

# EN: NeMo cache-aware streaming fast-conformer (NVIDIA stt_en_fastconformer_hybrid_large_streaming_80ms,
# transducer branch). Distributed as a tarball on the k2-fsa/sherpa-onnx GitHub asr-models release
# (not on HuggingFace). No bpe.model — NeMo uses tokens.txt only.
EN_DIR="$ASR_DIR/en"
EN_TARBALL="sherpa-onnx-nemo-streaming-fast-conformer-transducer-en-80ms-int8"
EN_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/${EN_TARBALL}.tar.bz2"
# Runtime asset dir: models/asr_streaming/en
if [ -s "$EN_DIR/encoder.int8.onnx" ] && [ "$(cat "$EN_DIR/.model-source" 2>/dev/null || true)" = "$EN_TARBALL" ]; then
    echo "exists: $EN_DIR/encoder.int8.onnx"
else
    echo "download: $EN_TARBALL"
    EN_TMP="$(mktemp -d)"
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar "$EN_URL" -o "$EN_TMP/en.tar.bz2"
    mkdir -p "$EN_DIR/test_wavs"
    tar -xjf "$EN_TMP/en.tar.bz2" -C "$EN_TMP" --strip-components=1
    cp "$EN_TMP/encoder.int8.onnx" "$EN_TMP/decoder.int8.onnx" "$EN_TMP/joiner.int8.onnx" "$EN_TMP/tokens.txt" "$EN_DIR/"
    cp "$EN_TMP/test_wavs/0.wav" "$EN_DIR/test_wavs/0.wav"
    echo "$EN_TARBALL" > "$EN_DIR/.model-source"
    rm -rf "$EN_TMP"
fi

PARAKEET_DIR="$ASR_OFFLINE_DIR/en"
PARAKEET_TARBALL="sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8"
PARAKEET_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/${PARAKEET_TARBALL}.tar.bz2"
if [ -s "$PARAKEET_DIR/model.int8.onnx" ] && [ -s "$PARAKEET_DIR/tokens.txt" ]; then
  echo "exists: $PARAKEET_DIR/model.int8.onnx"
else
  echo "Downloading EN offline final ASR model: $PARAKEET_TARBALL"
  tmp="$(mktemp -d)"
  download_if_missing "$PARAKEET_URL" "$tmp/${PARAKEET_TARBALL}.tar.bz2"
  tar -xjf "$tmp/${PARAKEET_TARBALL}.tar.bz2" -C "$tmp"
  mkdir -p "$PARAKEET_DIR"
  cp "$tmp/$PARAKEET_TARBALL/model.int8.onnx" "$PARAKEET_DIR/model.int8.onnx"
  cp "$tmp/$PARAKEET_TARBALL/tokens.txt" "$PARAKEET_DIR/tokens.txt"
  rm -rf "$tmp"
fi

VI_REPO="hynt/Zipformer-30M-RNNT-Streaming-6000h"
VI_DIR="$ASR_DIR/vi"
# Runtime asset dir: models/asr_streaming/vi
download_hf_file "$VI_REPO" "encoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx" "$VI_DIR/encoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx"
download_hf_file "$VI_REPO" "decoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx" "$VI_DIR/decoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx"
download_hf_file "$VI_REPO" "joiner-epoch-31-avg-11-chunk-16-left-128.fp16.onnx" "$VI_DIR/joiner-epoch-31-avg-11-chunk-16-left-128.fp16.onnx"
download_hf_file "$VI_REPO" "config.json" "$VI_DIR/config.json"
download_hf_file "$VI_REPO" "bpe.model" "$VI_DIR/bpe.model"
download_hf_file "$VI_REPO" "test_wavs/0.wav" "$VI_DIR/test_wavs/0.wav"

VI_OFFLINE_REPO="csukuangfj2/sherpa-onnx-zipformer-vi-30M-int8-2026-02-09"
VI_OFFLINE_DIR="$ASR_OFFLINE_DIR/vi"
download_hf_file "$VI_OFFLINE_REPO" "encoder.int8.onnx" "$VI_OFFLINE_DIR/encoder.int8.onnx"
download_hf_file "$VI_OFFLINE_REPO" "decoder.onnx" "$VI_OFFLINE_DIR/decoder.onnx"
download_hf_file "$VI_OFFLINE_REPO" "joiner.int8.onnx" "$VI_OFFLINE_DIR/joiner.int8.onnx"
download_hf_file "$VI_OFFLINE_REPO" "tokens.txt" "$VI_OFFLINE_DIR/tokens.txt"
download_hf_file "$VI_OFFLINE_REPO" "bpe.model" "$VI_OFFLINE_DIR/bpe.model"

ZH_REPO="k2-fsa/sherpa-onnx-streaming-zipformer-multi-zh-hans-2023-12-12"
ZH_DIR="$ASR_DIR/zh"
# Runtime asset dir: models/asr_streaming/zh
download_hf_file "$ZH_REPO" "encoder-epoch-20-avg-1-chunk-16-left-128.int8.onnx" "$ZH_DIR/encoder-epoch-20-avg-1-chunk-16-left-128.int8.onnx"
download_hf_file "$ZH_REPO" "decoder-epoch-20-avg-1-chunk-16-left-128.onnx" "$ZH_DIR/decoder-epoch-20-avg-1-chunk-16-left-128.onnx"
download_hf_file "$ZH_REPO" "joiner-epoch-20-avg-1-chunk-16-left-128.int8.onnx" "$ZH_DIR/joiner-epoch-20-avg-1-chunk-16-left-128.int8.onnx"
download_hf_file "$ZH_REPO" "tokens.txt" "$ZH_DIR/tokens.txt"
download_hf_file "$ZH_REPO" "bpe.model" "$ZH_DIR/bpe.model"
download_hf_file "$ZH_REPO" "test_wavs/DEV_T0000000000.wav" "$ZH_DIR/test_wavs/DEV_T0000000000.wav"

echo ""
echo "Streaming ASR models ready in $ASR_DIR"
