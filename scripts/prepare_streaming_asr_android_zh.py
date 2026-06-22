#!/usr/bin/env python3
"""Prepare a 250-sample Chinese Android streaming ASR benchmark set.

The Android benchmark runner consumes a flat WAV directory and a manifest with
language,audio_file,reference_text,dataset,split,domain columns. This script
uses FLEURS zh_cn validation samples from the Hugging Face dataset server and
normalizes them to mono 16 kHz PCM16 WAV files when needed.
"""

from __future__ import annotations

import argparse
import csv
import json
import shutil
import subprocess
import urllib.parse
import urllib.request
from pathlib import Path


DATASET = "google/fleurs"
CONFIG = "cmn_hans_cn"
SPLIT = "validation"


def rows_url(offset: int, length: int) -> str:
    params = {
        "dataset": DATASET,
        "config": CONFIG,
        "split": SPLIT,
        "offset": str(offset),
        "length": str(length),
    }
    return "https://datasets-server.huggingface.co/rows?" + urllib.parse.urlencode(params)


def urlopen_json(url: str, timeout: int = 240) -> dict:
    last_error: Exception | None = None
    for _ in range(3):
        try:
            with urllib.request.urlopen(url, timeout=timeout) as response:
                return json.load(response)
        except Exception as error:  # network-backed data prep; retry transient server failures
            last_error = error
    raise RuntimeError(f"Failed to fetch {url}: {last_error}") from last_error


def fetch_rows(count: int) -> list[dict]:
    rows: list[dict] = []
    offset = 0
    page_size = 100
    while len(rows) < count:
        length = min(page_size, count - len(rows))
        payload = urlopen_json(rows_url(offset, length))
        page = payload.get("rows", [])
        if not page:
            break
        rows.extend(page)
        offset += len(page)
    if len(rows) < count:
        raise RuntimeError(f"Need {count} FLEURS zh_cn rows, fetched {len(rows)}")
    return rows[:count]


def download(url: str, out: Path) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists() and out.stat().st_size > 0:
        return
    with urllib.request.urlopen(url, timeout=240) as response:
        out.write_bytes(response.read())


def convert_to_wav(source: Path, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    if target.exists() and target.stat().st_size > 0:
        return
    if source.suffix.lower() == ".wav":
        shutil.copy2(source, target)
        return
    subprocess.run(
        [
            "ffmpeg",
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-i",
            str(source),
            "-ac",
            "1",
            "-ar",
            "16000",
            "-sample_fmt",
            "s16",
            str(target),
        ],
        check=True,
    )


def write_manifest(path: Path, rows: list[dict[str, str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=[
                "language",
                "audio_file",
                "reference_text",
                "dataset",
                "split",
                "domain",
                "source_path",
            ],
        )
        writer.writeheader()
        writer.writerows(rows)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--count", type=int, default=250)
    parser.add_argument("--raw-dir", type=Path, default=Path("benchmark/data/fleurs_zh_cn_raw"))
    parser.add_argument("--normalized-dir", type=Path, default=Path("benchmark/data/streaming_asr_android_zh_250"))
    parser.add_argument(
        "--android-manifest",
        type=Path,
        default=Path("benchmark/manifests/streaming_asr_android_zh_250_manifest.csv"),
    )
    args = parser.parse_args()

    out_rows: list[dict[str, str]] = []
    for index, item in enumerate(fetch_rows(args.count)):
        row = item["row"]
        audio_items = row.get("audio") or []
        if not audio_items:
            raise RuntimeError(f"Missing audio for row {item.get('row_idx')}")
        row_idx = item["row_idx"]
        raw_path = args.raw_dir / f"google__fleurs__cmn_hans_cn__validation__{row_idx}.wav"
        download(audio_items[0]["src"], raw_path)

        normalized_path = args.normalized_dir / f"zh_{index:03d}_{raw_path.stem}.wav"
        convert_to_wav(raw_path, normalized_path)
        out_rows.append(
            {
                "language": "ZH",
                "audio_file": normalized_path.name,
                "reference_text": row.get("transcription", ""),
                "dataset": DATASET,
                "split": f"{CONFIG}/{SPLIT}",
                "domain": "multilingual_clean_validation",
                "source_path": str(raw_path),
            }
        )

    write_manifest(args.android_manifest, out_rows)
    print(f"Wrote {len(out_rows)} rows to {args.android_manifest}")
    print(f"Normalized WAV files in {args.normalized_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
