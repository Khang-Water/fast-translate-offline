#!/usr/bin/env python3
"""Prepare a balanced 300 EN + 300 VI Android streaming ASR benchmark set.

The Android benchmark reads WAV files only, so this script builds a device-ready
manifest and normalizes source audio into a flat WAV directory.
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


FLEURS_DATASET = "google/fleurs"
FLEURS_SPLIT = "validation"


def rows_url(config: str, offset: int, length: int) -> str:
    params = {
        "dataset": FLEURS_DATASET,
        "config": config,
        "split": FLEURS_SPLIT,
        "offset": str(offset),
        "length": str(length),
    }
    return "https://datasets-server.huggingface.co/rows?" + urllib.parse.urlencode(params)


def read_manifest(path: Path) -> list[dict[str, str]]:
    if not path.exists():
        return []
    with path.open("r", encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def write_manifest(path: Path, rows: list[dict[str, str]], fieldnames: list[str]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)


def download(url: str, out: Path) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists() and out.stat().st_size > 0:
        return
    with urllib.request.urlopen(url, timeout=180) as response:
        out.write_bytes(response.read())


def fetch_rows_page(config: str, offset: int, length: int) -> list[dict]:
    with urllib.request.urlopen(rows_url(config, offset=offset, length=length), timeout=120) as response:
        payload = json.load(response)
    return payload["rows"]


def fetch_fleurs_rows(config: str, language: str, count: int, raw_dir: Path) -> list[dict[str, str]]:
    payload_rows: list[dict] = []
    page_size = 100
    offset = 0
    while len(payload_rows) < count:
        page = fetch_rows_page(config, offset=offset, length=min(page_size, count - len(payload_rows)))
        if not page:
            break
        payload_rows.extend(page)
        offset += len(page)

    rows: list[dict[str, str]] = []
    for item in payload_rows[:count]:
        idx = item["row_idx"]
        row = item["row"]
        audio_items = row.get("audio") or []
        if not audio_items:
            continue
        file_name = f"google__fleurs__{config}__validation__{idx}.wav"
        audio_path = raw_dir / file_name
        download(audio_items[0]["src"], audio_path)
        rows.append(
            {
                "language": language,
                "audio_path": str(audio_path),
                "reference_text": row.get("transcription", ""),
                "dataset": FLEURS_DATASET,
                "split": f"{config}/{FLEURS_SPLIT}",
                "domain": "multilingual_clean_validation",
            }
        )
    return rows


def ensure_language_rows(rows: list[dict[str, str]], language: str, count: int, raw_dir: Path) -> list[dict[str, str]]:
    existing = [row for row in rows if row.get("language") == language]
    if len(existing) >= count:
        return rows

    if language != "VI":
        raise RuntimeError(f"Need {count} {language} rows, but only found {len(existing)}")

    fetched = fetch_fleurs_rows("vi_vn", "VI", count, raw_dir)
    seen = {(row.get("language"), Path(row.get("audio_path", "")).name) for row in rows}
    added = [row for row in fetched if (row.get("language"), Path(row.get("audio_path", "")).name) not in seen]
    rows.extend(added)
    if len([row for row in rows if row.get("language") == language]) < count:
        raise RuntimeError(f"Need {count} {language} rows after fetch, still not enough")
    return rows


def source_path(row: dict[str, str]) -> Path:
    return Path(row.get("audio_path") or row.get("source_path") or "")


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


def select_rows(rows: list[dict[str, str]], language: str, count: int) -> list[dict[str, str]]:
    selected = [row for row in rows if row.get("language") == language and source_path(row).exists()]
    selected.sort(key=lambda row: (row.get("dataset", ""), row.get("split", ""), row.get("domain", ""), source_path(row).name))
    if len(selected) < count:
        raise RuntimeError(f"Need {count} existing {language} audio files, found {len(selected)}")
    return selected[:count]


def build_android_rows(rows: list[dict[str, str]], normalized_dir: Path) -> list[dict[str, str]]:
    out: list[dict[str, str]] = []
    for index, row in enumerate(rows):
        lang = row["language"].lower()
        src = source_path(row)
        target = normalized_dir / f"{lang}_{index:03d}_{src.stem}.wav"
        convert_to_wav(src, target)
        out.append(
            {
                "language": row["language"],
                "audio_file": target.name,
                "reference_text": row.get("reference_text", ""),
                "dataset": row.get("dataset", ""),
                "split": row.get("split", ""),
                "domain": row.get("domain", ""),
                "source_path": str(src),
            }
        )
    return out


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--count-per-language", type=int, default=300)
    parser.add_argument("--source-manifest", type=Path, default=Path("benchmark/manifests/hf_streaming_full_manifest.csv"))
    parser.add_argument("--raw-dir", type=Path, default=Path("benchmark/data/hf_streaming_full"))
    parser.add_argument("--normalized-dir", type=Path, default=Path("benchmark/data/streaming_asr_android_300x2"))
    parser.add_argument("--android-manifest", type=Path, default=Path("benchmark/manifests/streaming_asr_android_300x2_manifest.csv"))
    args = parser.parse_args()

    source_rows = read_manifest(args.source_manifest)
    source_rows = ensure_language_rows(source_rows, "EN", args.count_per_language, args.raw_dir)
    source_rows = ensure_language_rows(source_rows, "VI", args.count_per_language, args.raw_dir)
    write_manifest(
        args.source_manifest,
        source_rows,
        ["language", "audio_path", "reference_text", "dataset", "split", "domain"],
    )

    selected = select_rows(source_rows, "EN", args.count_per_language) + select_rows(source_rows, "VI", args.count_per_language)
    android_rows = build_android_rows(selected, args.normalized_dir)
    write_manifest(
        args.android_manifest,
        android_rows,
        ["language", "audio_file", "reference_text", "dataset", "split", "domain", "source_path"],
    )
    print(f"Wrote {len(android_rows)} rows to {args.android_manifest}")
    print(f"Normalized WAV files in {args.normalized_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
