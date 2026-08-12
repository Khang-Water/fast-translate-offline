#!/usr/bin/env bash
# Install pinned, already-INT8 Namo semantic turn detectors for local offline use.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ASSETS_DIR="$ROOT_DIR/app/src/main/assets/models/turn_detector"

repo_for_lang() {
    case "$1" in
        vi) echo "videosdk-live/Namo-Turn-Detector-v1-Vietnamese" ;;
        en) echo "videosdk-live/Namo-Turn-Detector-v1-English" ;;
        zh) echo "videosdk-live/Namo-Turn-Detector-v1-Chinese" ;;
        *) return 1 ;;
    esac
}

revision_for_lang() {
    case "$1" in
        vi) echo "b9521d649636b6fb24408846e16364b399c8f9b6" ;;
        en) echo "4dcc9713be5071ef43e510f72b1eefcb2f99cb04" ;;
        zh) echo "b73cbe0147e11d375f0ee467efa1c35d51f69703" ;;
        *) return 1 ;;
    esac
}

download() {
    local url="$1" out="$2"
    local tmp="${out}.part"
    curl -L --fail --retry 3 --retry-delay 2 --progress-bar "$url" -o "$tmp"
    test -s "$tmp"
    mv "$tmp" "$out"
}

setup_lang() {
    local lang="$1" repo revision dir marker expected
    repo="$(repo_for_lang "$lang")" || {
        echo "ERROR: unknown language '$lang'; expected vi, en, or zh" >&2
        return 2
    }
    revision="$(revision_for_lang "$lang")"
    dir="$ASSETS_DIR/$lang"
    marker="$dir/.source-revision"
    expected="$repo@$revision"
    mkdir -p "$dir"

    if [[ -s "$dir/model_int8.onnx" && -s "$dir/vocab.txt" && \
          -s "$dir/tokenizer_config.json" && -f "$marker" && \
          "$(cat "$marker")" == "$expected" ]]; then
        echo "exists: semantic VAD $lang ($revision)"
        return
    fi

    echo "install: semantic VAD $lang ($revision)"
    download "https://huggingface.co/$repo/resolve/$revision/model_quant.onnx?download=true" \
        "$dir/model_int8.onnx"
    download "https://huggingface.co/$repo/resolve/$revision/vocab.txt?download=true" \
        "$dir/vocab.txt"
    download "https://huggingface.co/$repo/resolve/$revision/tokenizer_config.json?download=true" \
        "$dir/tokenizer_config.json"
    printf '%s\n' "$expected" > "$marker"
}

LANGS=("$@")
if [[ ${#LANGS[@]} -eq 0 ]]; then
    LANGS=(vi en zh)
fi

for lang in "${LANGS[@]}"; do
    setup_lang "$lang"
done

echo "Semantic VAD models ready in $ASSETS_DIR"
