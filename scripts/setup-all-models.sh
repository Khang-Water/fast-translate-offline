#!/usr/bin/env bash
# Prepare all local runtime assets needed by the Android app after a fresh clone.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

bash "$ROOT_DIR/scripts/setup-libs.sh"
# Forward args (e.g. --force, --only en_vi) to the MT export only.
bash "$ROOT_DIR/scripts/setup-models.sh" "$@"
bash "$ROOT_DIR/scripts/setup-asr-models.sh"
bash "$ROOT_DIR/scripts/setup-turn-detector.sh"
bash "$ROOT_DIR/scripts/setup-capu.sh"
bash "$ROOT_DIR/scripts/setup-spoken-norm.sh"

echo ""
echo "All runtime libraries and models are ready."
