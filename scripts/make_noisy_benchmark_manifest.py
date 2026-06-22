#!/usr/bin/env python3
"""Create deterministic noisy copies of benchmark audio at a target SNR."""

from __future__ import annotations

import argparse
import csv
from pathlib import Path

import numpy as np
import soundfile as sf


def add_white_noise(audio: np.ndarray, snr_db: float, seed: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    noise = rng.normal(0.0, 1.0, size=audio.shape).astype("float32")
    signal_power = float(np.mean(audio**2))
    noise_power = float(np.mean(noise**2))
    if signal_power <= 0 or noise_power <= 0:
        return audio
    target_noise_power = signal_power / (10 ** (snr_db / 10.0))
    noisy = audio + noise * np.sqrt(target_noise_power / noise_power)
    return np.clip(noisy, -1.0, 1.0).astype("float32")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input-manifest", type=Path, required=True)
    parser.add_argument("--out-dir", type=Path, required=True)
    parser.add_argument("--out-manifest", type=Path, required=True)
    parser.add_argument("--snr-db", type=float, default=10.0)
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    args.out_manifest.parent.mkdir(parents=True, exist_ok=True)
    rows = list(csv.DictReader(args.input_manifest.open("r", encoding="utf-8-sig")))
    out_rows = []
    for index, row in enumerate(rows):
        audio_path = Path(row["audio_path"])
        audio, sample_rate = sf.read(str(audio_path), dtype="float32", always_2d=False)
        if audio.ndim != 1:
            continue
        noisy = add_white_noise(audio, args.snr_db, args.seed + index)
        out_path = args.out_dir / f"{audio_path.stem}_snr{int(args.snr_db)}.wav"
        sf.write(str(out_path), noisy, sample_rate, subtype="PCM_16")
        out_row = dict(row)
        out_row["audio_path"] = str(out_path)
        out_row["domain"] = f"{row.get('domain', '')}_white_noise_snr{int(args.snr_db)}"
        out_rows.append(out_row)

    with args.out_manifest.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=["language", "audio_path", "reference_text", "dataset", "split", "domain"],
        )
        writer.writeheader()
        writer.writerows(out_rows)

    print(f"Wrote {len(out_rows)} noisy rows to {args.out_manifest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
