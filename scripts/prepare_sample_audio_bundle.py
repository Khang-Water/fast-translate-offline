#!/usr/bin/env python3
"""Download a tiny EN/VI clean + noisy audio bundle for teammate testing.

Default output:
  benchmark/data/sample_audio_bundle/
  benchmark/manifests/sample_audio_bundle_manifest.csv

The script intentionally uses only Python standard library modules so teammates
can run it without installing extra Python packages.
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import random
import struct
import urllib.parse
import urllib.request
import wave
from pathlib import Path
from typing import NamedTuple


class DatasetSpec(NamedTuple):
    dataset: str
    config: str
    split: str
    language: str
    domain: str
    text_key: str
    offset: int = 0


class ManifestRow(NamedTuple):
    language: str
    condition: str
    audio_path: Path
    reference_text: str
    dataset: str
    split: str
    domain: str


class WavParams(NamedTuple):
    nchannels: int
    sampwidth: int
    framerate: int


DATASETS = [
    DatasetSpec(
        dataset="google/fleurs",
        config="en_us",
        split="validation",
        language="EN",
        domain="english_clean_fleurs",
        text_key="transcription",
    ),
    DatasetSpec(
        dataset="google/fleurs",
        config="vi_vn",
        split="validation",
        language="VI",
        domain="vietnamese_clean_fleurs",
        text_key="transcription",
    ),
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


def fetch_rows(spec: DatasetSpec, count: int) -> list[dict]:
    url = rows_url(spec.dataset, spec.config, spec.split, spec.offset, count)
    with urllib.request.urlopen(url, timeout=120) as response:
        payload = json.load(response)
    return payload["rows"]


def download(url: str, out: Path) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists() and out.stat().st_size > 0:
        return
    with urllib.request.urlopen(url, timeout=180) as response:
        out.write_bytes(response.read())


def read_wav_chunks(path: Path) -> dict[bytes, bytes]:
    data = path.read_bytes()
    if len(data) < 12 or data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise ValueError(f"{path} is not a RIFF/WAVE file")

    chunks: dict[bytes, bytes] = {}
    pos = 12
    while pos + 8 <= len(data):
        chunk_id = data[pos : pos + 4]
        chunk_size = struct.unpack("<I", data[pos + 4 : pos + 8])[0]
        start = pos + 8
        end = start + chunk_size
        chunks[chunk_id] = data[start:end]
        pos = end + (chunk_size % 2)
    return chunks


def read_wav_samples(path: Path) -> tuple[WavParams, list[int]]:
    chunks = read_wav_chunks(path)
    if b"fmt " not in chunks or b"data" not in chunks:
        raise ValueError(f"{path} is missing fmt or data chunk")

    fmt = chunks[b"fmt "]
    audio_format, channels, sample_rate, _byte_rate, block_align, bits = struct.unpack("<HHIIHH", fmt[:16])
    raw = chunks[b"data"]

    if audio_format == 1 and bits == 16:
        samples = list(struct.unpack("<" + "h" * (len(raw) // 2), raw))
    elif audio_format == 3 and bits == 32:
        floats = struct.unpack("<" + "f" * (len(raw) // 4), raw)
        samples = [max(-32768, min(32767, int(round(value * 32768)))) for value in floats]
    else:
        raise ValueError(f"{path} has unsupported WAV format={audio_format}, bits={bits}")

    if block_align <= 0:
        raise ValueError(f"{path} has invalid block align={block_align}")
    return WavParams(channels, 2, sample_rate), samples


def write_pcm16_wav(path: Path, params: WavParams, samples: list[int]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    frames = struct.pack("<" + "h" * len(samples), *samples)
    with wave.open(str(path), "wb") as writer:
        writer.setnchannels(params.nchannels)
        writer.setsampwidth(2)
        writer.setframerate(params.framerate)
        writer.writeframes(frames)


def normalize_pcm16_wav(path: Path) -> None:
    params, samples = read_wav_samples(path)
    tmp = path.with_suffix(path.suffix + ".tmp")
    write_pcm16_wav(tmp, params, samples)
    tmp.replace(path)


def add_white_noise(samples: list[int], snr_db: float, seed: int) -> list[int]:
    if not samples:
        return samples
    signal_power = sum(float(sample) * float(sample) for sample in samples) / len(samples)
    if signal_power <= 0:
        return samples

    rng = random.Random(seed)
    raw_noise = [rng.gauss(0.0, 1.0) for _ in samples]
    noise_power = sum(value * value for value in raw_noise) / len(raw_noise)
    target_noise_power = signal_power / (10 ** (snr_db / 10.0))
    scale = math.sqrt(target_noise_power / noise_power)

    noisy = []
    for sample, noise in zip(samples, raw_noise):
        value = int(round(sample + noise * scale))
        noisy.append(max(-32768, min(32767, value)))
    return noisy


def make_noisy_wav(clean_path: Path, noisy_path: Path, snr_db: float, seed: int) -> None:
    if noisy_path.exists() and noisy_path.stat().st_size > 0:
        return
    params, samples = read_wav_samples(clean_path)
    write_pcm16_wav(noisy_path, params, add_white_noise(samples, snr_db, seed))


def write_manifest(path: Path, rows: list[ManifestRow]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(
            f,
            fieldnames=[
                "language",
                "condition",
                "audio_path",
                "reference_text",
                "dataset",
                "split",
                "domain",
            ],
        )
        writer.writeheader()
        for row in rows:
            writer.writerow(
                {
                    "language": row.language,
                    "condition": row.condition,
                    "audio_path": str(row.audio_path),
                    "reference_text": row.reference_text,
                    "dataset": row.dataset,
                    "split": row.split,
                    "domain": row.domain,
                }
            )


def build_bundle(out_dir: Path, manifest: Path, count: int, snr_db: float) -> int:
    out_dir.mkdir(parents=True, exist_ok=True)
    rows_out: list[ManifestRow] = []
    noisy_label = f"noisy_snr{int(snr_db)}"

    for spec in DATASETS:
        for item in fetch_rows(spec, count):
            idx = item["row_idx"]
            row = item["row"]
            audio_items = row["audio"]
            if not audio_items:
                continue

            clean_name = f"{spec.language.lower()}_clean_fleurs_{idx}.wav"
            clean_path = out_dir / clean_name
            download(audio_items[0]["src"], clean_path)
            normalize_pcm16_wav(clean_path)
            reference = row.get(spec.text_key, "")
            rows_out.append(
                ManifestRow(
                    spec.language,
                    "clean",
                    clean_path,
                    reference,
                    spec.dataset,
                    f"{spec.config}/{spec.split}",
                    spec.domain,
                )
            )

            noisy_name = f"{spec.language.lower()}_{noisy_label}_fleurs_{idx}.wav"
            noisy_path = out_dir / noisy_name
            make_noisy_wav(clean_path, noisy_path, snr_db, seed=idx + (1000 if spec.language == "VI" else 0))
            rows_out.append(
                ManifestRow(
                    spec.language,
                    noisy_label,
                    noisy_path,
                    reference,
                    spec.dataset,
                    f"{spec.config}/{spec.split}",
                    f"{spec.domain}_white_noise_snr{int(snr_db)}",
                )
            )

    write_manifest(manifest, rows_out)
    return len(rows_out)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--count", type=int, default=2, help="Clean samples per language.")
    parser.add_argument("--out-dir", type=Path, default=Path("benchmark/data/sample_audio_bundle"))
    parser.add_argument(
        "--manifest",
        type=Path,
        default=Path("benchmark/manifests/sample_audio_bundle_manifest.csv"),
    )
    parser.add_argument("--snr-db", type=float, default=10.0)
    args = parser.parse_args()

    written = build_bundle(args.out_dir, args.manifest, args.count, args.snr_db)
    print(f"Wrote {written} manifest rows to {args.manifest}")
    print(f"Audio files are in {args.out_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
