#!/usr/bin/env bash
# Download Namo-Turn-Detector-v1 (text-based semantic VAD) for one or more languages and
# int8-quantize each into app/src/main/assets/models/turn_detector/<lang>/.
#
# Usage: scripts/setup-turn-detector.sh [vi en zh ...]   (default: vi en zh)
#
# All three languages share the distilbert-base-multilingual-cased base; only the fine-tuned
# weights (and the runtime's per-language text preprocessing) differ. The HF model
# (model_quant.onnx) is ~135MB; dynamic int8 quantization is applied so the on-disk filename
# matches the runtime (NamoTurnDetector.MODEL_FILE = model_int8.onnx).
#
# Requires Python with onnxruntime installed (pip install onnxruntime) for the quantize step.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS_DIR="$ROOT_DIR/app/src/main/assets/models/turn_detector"
PYTHON_BIN="${PYTHON_BIN:-python3}"

# lang code -> HuggingFace repo
repo_for_lang() {
    case "$1" in
        vi) echo "videosdk-live/Namo-Turn-Detector-v1-Vietnamese" ;;
        en) echo "videosdk-live/Namo-Turn-Detector-v1-English" ;;
        zh) echo "videosdk-live/Namo-Turn-Detector-v1-Chinese" ;;
        *) echo "" ;;
    esac
}

download_if_missing() {
    local url="$1"
    local out="$2"
    mkdir -p "$(dirname "$out")"
    if [ -s "$out" ]; then
        echo "exists: $out"
        return
    fi
    echo "download: $(basename "$out")"
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar "$url" -o "$out"
}

download_hf_file() {
    local repo="$1"
    local file="$2"
    local out="$3"
    download_if_missing "https://huggingface.co/$repo/resolve/main/$file?download=true" "$out"
}

setup_lang() {
    local lang="$1"
    local repo
    repo="$(repo_for_lang "$lang")"
    if [ -z "$repo" ]; then
        echo "skip: unknown lang '$lang' (expected vi|en|zh)"
        return
    fi

    local td_dir="$ASSETS_DIR/$lang"
    mkdir -p "$td_dir"

    # Tokenizer assets (small) straight into the runtime dir.
    download_hf_file "$repo" "vocab.txt" "$td_dir/vocab.txt"
    download_hf_file "$repo" "tokenizer_config.json" "$td_dir/tokenizer_config.json"

    # Model: download fp16, then dynamic int8-quantize. Skip both if the int8 model already exists.
    local out_model="$td_dir/model_int8.onnx"
    if [ -s "$out_model" ]; then
        echo "exists: $out_model"
        return
    fi

    local raw_model
    raw_model="$(mktemp -t "namo_${lang}.XXXXXX").onnx"
    trap 'rm -f "$raw_model"' RETURN
    echo "download: [$lang] model_quant.onnx (~130MB)"
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar \
        "https://huggingface.co/$repo/resolve/main/model_quant.onnx?download=true" -o "$raw_model"

    # HF's model_quant.onnx is already int8 dynamic-quantized, so it loads as-is at runtime.
    # If onnxruntime is installed we re-run quantize_dynamic for byte-for-byte parity with the
    # original VI export; otherwise we just place the file under the runtime's expected name.
    if "$PYTHON_BIN" -c "import onnxruntime.quantization" >/dev/null 2>&1; then
        echo "quantize: [$lang] model_quant.onnx -> model_int8.onnx (int8 dynamic)"
        "$PYTHON_BIN" - "$raw_model" "$out_model" <<'PY'
import sys
from onnxruntime.quantization import quantize_dynamic, QuantType

src, dst = sys.argv[1], sys.argv[2]
quantize_dynamic(src, dst, weight_type=QuantType.QInt8)
print("wrote", dst)
PY
    else
        echo "note: onnxruntime not installed — using already-quantized model_quant.onnx as-is"
        cp "$raw_model" "$out_model"
    fi
}

LANGS=("$@")
if [ "${#LANGS[@]}" -eq 0 ]; then
    LANGS=(vi en zh)
fi

for lang in "${LANGS[@]}"; do
    echo "=== turn detector: $lang ==="
    setup_lang "$lang"
done

echo ""
echo "Turn detector (semantic VAD) ready in $ASSETS_DIR"
