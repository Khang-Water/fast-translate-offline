#!/usr/bin/env bash
# Tai pre-built AAR ve app/libs/ - chay 1 lan sau khi clone.
# Cac file nay bi gitignore (qua lon de commit).

set -euo pipefail

SHERPA_VERSION="1.13.2"
SHERPA_AAR="sherpa-onnx-${SHERPA_VERSION}.aar"
SHERPA_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v${SHERPA_VERSION}/${SHERPA_AAR}"

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
LIBS_DIR="$ROOT_DIR/app/libs"
TTS_DIR="$ROOT_DIR/app/src/main/assets/models/tts"
mkdir -p "$LIBS_DIR"

if [ -f "$LIBS_DIR/$SHERPA_AAR" ] && ! unzip -tq "$LIBS_DIR/$SHERPA_AAR" >/dev/null 2>&1; then
    echo "$SHERPA_AAR is corrupt, re-downloading."
    rm -f "$LIBS_DIR/$SHERPA_AAR"
fi

if [ -f "$LIBS_DIR/$SHERPA_AAR" ]; then
    echo "$SHERPA_AAR already exists, skipping."
else
    echo "Downloading $SHERPA_AAR (~55 MB)..."
    curl -L --progress-bar "$SHERPA_URL" -o "$LIBS_DIR/$SHERPA_AAR"
    echo "Downloaded: $LIBS_DIR/$SHERPA_AAR"
fi

# Đổi tên ONNX Runtime mà sherpa-onnx bundle (libonnxruntime.so -> libort_sherpa.so) để
# KHÔNG đụng libonnxruntime.so của onnxruntime-android (MT/OPUS-MT). 2 build onnxruntime
# (k2-fsa vs Microsoft) export OrtGetApiBase khác symbol-version -> nếu trùng tên thì 1
# trong 2 JNI crash UnsatisfiedLinkError. Patch idempotent; cần JDK (đã có để build Android).
echo "Patching sherpa AAR (rename bundled ONNX Runtime SONAME)..."
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
PATCH_SCRIPT="$ROOT_DIR/scripts/patch-sherpa-onnxruntime.java"
PATCH_AAR="$LIBS_DIR/$SHERPA_AAR"
if [ -f "${JAVA_BIN}.exe" ]; then
    JAVA_BIN="${JAVA_BIN}.exe"
    if command -v wslpath >/dev/null 2>&1; then
        PATCH_SCRIPT="$(wslpath -w "$PATCH_SCRIPT")"
        PATCH_AAR="$(wslpath -w "$PATCH_AAR")"
    fi
fi
"$JAVA_BIN" "$PATCH_SCRIPT" "$PATCH_AAR"

TTS_BASE_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"

# PHẢI dùng bản convert sẵn của sherpa-onnx (có 'sample_rate' trong metadata onnx).
# KHÔNG dùng .onnx raw từ rhasspy/piper -> thiếu metadata -> sherpa-onnx crash native.
fetch_voice() {
    local archive="$1" dest="$2" marker="$3"
    local dest_dir="$TTS_DIR/$dest"
    local source_marker="$dest_dir/.voice-source"
    if [ -f "$dest_dir/$marker" ] &&
       [ -f "$source_marker" ] &&
       [ "$(cat "$source_marker")" = "$archive" ]; then
        echo "Voice $dest already exists, skipping."
        return
    fi
    echo "Downloading voice $archive..."
    local tmp
    tmp="$(mktemp -d)"
    curl -L --progress-bar "$TTS_BASE_URL/$archive" -o "$tmp/$archive"
    tar -xjf "$tmp/$archive" -C "$tmp"
    rm -rf "$dest_dir"
    mkdir -p "$dest_dir"
    local extracted="$tmp/${archive%.tar.bz2}"
    cp -r "$extracted"/. "$dest_dir/"
    printf '%s' "$archive" > "$source_marker"
    rm -rf "$tmp"
    echo "Voice $dest ready: $dest_dir"
}

fetch_hf_piper_voice() {
    local repo="$1" revision="$2" dest="$3" model="$4"
    local model_sha="$5" tokens_sha="$6" lexicon_sha="$7"
    local dest_dir="$TTS_DIR/$dest"
    local source_id="hf-lexicon:$repo@$revision"
    local source_marker="$dest_dir/.voice-source"
    if [ -f "$dest_dir/$model" ] &&
       [ -f "$source_marker" ] &&
       [ "$(cat "$source_marker")" = "$source_id" ]; then
        echo "Voice $dest already exists, skipping."
        return
    fi
    echo "Downloading Piper voice $repo..."
    local tmp
    tmp="$(mktemp -d)"
    curl -L --fail --progress-bar "https://huggingface.co/$repo/resolve/$revision/$model" -o "$tmp/$model"
    curl -L --fail --progress-bar "https://huggingface.co/$repo/resolve/$revision/tokens.txt" -o "$tmp/tokens.txt"
    curl -L --fail --progress-bar "https://huggingface.co/$repo/resolve/$revision/lexicon.txt" -o "$tmp/lexicon.txt"
    printf '%s  %s\n' "$model_sha" "$tmp/$model" | sha256sum -c -
    printf '%s  %s\n' "$tokens_sha" "$tmp/tokens.txt" | sha256sum -c -
    printf '%s  %s\n' "$lexicon_sha" "$tmp/lexicon.txt" | sha256sum -c -
    rm -rf "$dest_dir"
    mkdir -p "$dest_dir"
    cp -r "$tmp"/. "$dest_dir/"
    printf '%s' "$source_id" > "$source_marker"
    rm -rf "$tmp"
    echo "Voice $dest ready: $dest_dir"
}

fetch_voice "vits-piper-vi_VN-vais1000-medium.tar.bz2" "vi" "vi_VN-vais1000-medium.onnx"
# EN dùng voice amy (khớp TtsEngineSherpa.modelFile = en_US-amy-medium.onnx).
fetch_voice "vits-piper-en_US-amy-medium.tar.bz2" "en" "en_US-amy-medium.onnx"
# ZH dùng Piper huayan x_low (~20.6 MB ONNX), nhẹ hơn medium.
fetch_hf_piper_voice \
    "csukuangfj/vits-piper-zh_CN-huayan-x_low" \
    "bf8284cf534fd7328467afd3c8b3eb992eedc02a" \
    "zh" \
    "zh_CN-huayan-x_low.onnx" \
    "74ab713ba7c6d5e8b0b690a85d468c8fe7a4bc531759dbada9a47ced6007af71" \
    "42d1a69ed2b91a51928a711aa228ed9f3dc021c6d359a3e9c4f37eb1d20f80bd" \
    "13e5192297791d93f8d63c353a0568f8ebb57a3a229dfb041043bcd230b3059d"

echo "Done. Mở app (push-to-talk) — cần thêm scripts/setup-asr-models.sh cho ASR."
