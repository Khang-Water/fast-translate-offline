#!/usr/bin/env bash
# Prepare all local runtime assets needed by the Android app after a fresh clone.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

bash "$ROOT_DIR/scripts/setup-libs.sh"
# Forward args (e.g. --force, --only en_vi) to the MT export only.
bash "$ROOT_DIR/scripts/setup-models.sh" "$@"
bash "$ROOT_DIR/scripts/setup-asr-models.sh"
bash "$ROOT_DIR/scripts/setup-turn-detector.sh"

echo ""
echo "All runtime libraries and models are ready."

# Optional: VI capitalization+punctuation restorer (vibert-capu) used to feed the
# semantic turn detector nicer text. There is NO public ONNX for it (custom int8
# export of dragonSwing/vibert-capu) — the app degrades gracefully without it.
CAPU="$ROOT_DIR/app/src/main/assets/models/punctuation/vi/vibert-capu.int8.onnx"
if [[ ! -f "$CAPU" ]]; then
  echo ""
  echo "NOTE: optional capu restorer missing ($CAPU)."
  echo "      Semantic VAD still works (detector runs on raw lowercase ASR text)."
  echo "      To enable, export+quantize dragonSwing/vibert-capu to ONNX manually."
fi
