#!/usr/bin/env python3
"""Extract a small ViASR-Bench subset from the downloaded zip."""

from __future__ import annotations

import argparse
import csv
import pickle
import zipfile
from pathlib import Path


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--zip", type=Path, default=Path("benchmark/downloads/vi_asr_bench.zip"))
    parser.add_argument("--count", type=int, default=20)
    parser.add_argument("--out-dir", type=Path, default=Path("benchmark/data/viasr_bench_subset"))
    parser.add_argument("--manifest", type=Path, default=Path("benchmark/manifests/viasr_bench_manifest.csv"))
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    args.manifest.parent.mkdir(parents=True, exist_ok=True)

    with zipfile.ZipFile(args.zip) as zf:
        meta_name = "vi_asr_bench/eval/eval_N600_seed42.pkl"
        metadata = pickle.loads(zf.read(meta_name))
        rows = []
        for item in metadata[: args.count]:
            wav_path = item["wav_path"]
            out_path = args.out_dir / Path(wav_path).name
            if not out_path.exists():
                out_path.write_bytes(zf.read(wav_path))
            rows.append(
                {
                    "language": "VI",
                    "audio_path": str(out_path),
                    "reference_text": item["transcript"],
                    "dataset": "anhndbk/ViASRQuantizationBench",
                    "split": "evaluation",
                    "domain": "vietnamese_podcast_bud500_hard",
                }
            )

    with args.manifest.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=["language", "audio_path", "reference_text", "dataset", "split", "domain"],
        )
        writer.writeheader()
        writer.writerows(rows)

    print(f"Wrote {len(rows)} rows to {args.manifest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
