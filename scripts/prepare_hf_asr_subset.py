#!/usr/bin/env python3
"""Download small ASR benchmark subsets via the Hugging Face dataset server."""

from __future__ import annotations

import argparse
import csv
import json
import urllib.parse
import urllib.request
from pathlib import Path


DATASETS = [
    {
        "dataset": "openslr/librispeech_asr",
        "config": "clean",
        "split": "test",
        "language": "EN",
        "domain": "read_speech_clean",
        "text_key": "text",
        "audio_ext": ".flac",
        "offset": 0,
    },
    {
        "dataset": "openslr/librispeech_asr",
        "config": "other",
        "split": "test",
        "language": "EN",
        "domain": "read_speech_other_harder",
        "text_key": "text",
        "audio_ext": ".flac",
        "offset": 0,
    },
    {
        "dataset": "google/fleurs",
        "config": "en_us",
        "split": "validation",
        "language": "EN",
        "domain": "multilingual_clean_validation",
        "text_key": "transcription",
        "audio_ext": ".wav",
        "offset": 0,
    },
    {
        "dataset": "google/fleurs",
        "config": "vi_vn",
        "split": "validation",
        "language": "VI",
        "domain": "multilingual_clean_validation",
        "text_key": "transcription",
        "audio_ext": ".wav",
        "offset": 0,
    },
    {
        "dataset": "MLCommons/peoples_speech",
        "config": "clean",
        "split": "test",
        "language": "EN",
        "domain": "diverse_web_clean",
        "text_key": "text",
        "audio_ext": ".flac",
        "offset": 0,
    },
    {
        "dataset": "MLCommons/peoples_speech",
        "config": "dirty",
        "split": "validation",
        "language": "EN",
        "domain": "diverse_web_dirty_hard_validation",
        "text_key": "text",
        "audio_ext": ".flac",
        "offset": 0,
    },
    {
        "dataset": "MLCommons/peoples_speech",
        "config": "dirty",
        "split": "train",
        "language": "EN",
        "domain": "diverse_web_dirty_hard_train",
        "text_key": "text",
        "audio_ext": ".flac",
        "offset": 0,
    },
]


def rows_url(dataset: str, config: str, split: str, offset: int, length: int) -> str:
    params = {
        "dataset": dataset,
        "config": config,
        "split": split,
        "offset": str(offset),
        "length": str(length),
    }
    return "https://datasets-server.huggingface.co/rows?" + urllib.parse.urlencode(params)


def fetch_rows(spec: dict, count: int) -> list[dict]:
    url = rows_url(spec["dataset"], spec["config"], spec["split"], spec.get("offset", 0), count)
    with urllib.request.urlopen(url, timeout=120) as response:
        payload = json.load(response)
    return payload["rows"]


def download(url: str, out: Path) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists() and out.stat().st_size > 0:
        return
    with urllib.request.urlopen(url, timeout=180) as response:
        out.write_bytes(response.read())


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--count", type=int, default=5)
    parser.add_argument("--out-dir", type=Path, default=Path("benchmark/data/hf_subset"))
    parser.add_argument("--manifest", type=Path, default=Path("benchmark/manifests/hf_subset_manifest.csv"))
    args = parser.parse_args()

    args.out_dir.mkdir(parents=True, exist_ok=True)
    args.manifest.parent.mkdir(parents=True, exist_ok=True)

    rows_out = []
    for spec in DATASETS:
        for item in fetch_rows(spec, args.count):
            idx = item["row_idx"]
            row = item["row"]
            audio_items = row["audio"]
            if not audio_items:
                continue
            audio_url = audio_items[0]["src"]
            dataset_slug = spec["dataset"].replace("/", "__")
            file_name = f"{dataset_slug}__{spec['config']}__{spec['split']}__{idx}{spec['audio_ext']}"
            audio_path = args.out_dir / file_name
            download(audio_url, audio_path)
            rows_out.append(
                {
                    "language": spec["language"],
                    "audio_path": str(audio_path),
                    "reference_text": row.get(spec["text_key"], ""),
                    "dataset": spec["dataset"],
                    "split": f"{spec['config']}/{spec['split']}",
                    "domain": spec["domain"],
                }
            )

    with args.manifest.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=["language", "audio_path", "reference_text", "dataset", "split", "domain"],
        )
        writer.writeheader()
        writer.writerows(rows_out)

    print(f"Wrote {len(rows_out)} rows to {args.manifest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
