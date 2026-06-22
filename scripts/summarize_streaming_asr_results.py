#!/usr/bin/env python3
"""Write a Markdown summary for StreamingAsrFullBenchmarkTest CSV output."""

from __future__ import annotations

import argparse
import csv
import statistics
from collections import defaultdict
from pathlib import Path


def as_float(row: dict[str, str], key: str) -> float | None:
    value = row.get(key, "").strip()
    if not value:
        return None
    return float(value)


def as_int(row: dict[str, str], key: str) -> int | None:
    value = row.get(key, "").strip()
    if not value:
        return None
    return int(float(value))


def avg(values: list[float | int | None]) -> float | None:
    filtered = [float(value) for value in values if value is not None]
    return sum(filtered) / len(filtered) if filtered else None


def med(values: list[float | int | None]) -> float | None:
    filtered = [float(value) for value in values if value is not None]
    return statistics.median(filtered) if filtered else None


def fmt(value: float | None, places: int = 4) -> str:
    return "" if value is None else f"{value:.{places}f}"


def summarize_group(label: str, rows: list[dict[str, str]]) -> str:
    blanks = sum(1 for row in rows if not row.get("transcript", "").strip())
    blank_pct = blanks * 100.0 / len(rows) if rows else 0.0
    values = {
        "wer": [as_float(row, "wer") for row in rows],
        "cer": [as_float(row, "cer") for row in rows],
        "rtf_wall": [as_float(row, "rtf_wall") for row in rows],
        "rtf_inference": [as_float(row, "rtf_inference") for row in rows],
        "wall_ms": [as_float(row, "wall_ms") for row in rows],
        "first_event_ms": [as_float(row, "first_event_ms") for row in rows],
        "final_events": [as_float(row, "final_events") for row in rows],
        "ram_mb": [as_float(row, "ram_mb") for row in rows],
    }
    return (
        f"| {label} | {len(rows)} | {blanks} ({blank_pct:.1f}%) | "
        f"{fmt(avg(values['wer']))} | {fmt(med(values['wer']))} | "
        f"{fmt(avg(values['cer']))} | {fmt(med(values['cer']))} | "
        f"{fmt(avg(values['rtf_wall']))} | {fmt(avg(values['rtf_inference']))} | "
        f"{fmt(avg(values['wall_ms']), 1)} | {fmt(avg(values['first_event_ms']), 1)} | "
        f"{fmt(avg(values['final_events']))} | {fmt(avg(values['ram_mb']), 1)} |"
    )


def preview(text: str, limit: int = 80) -> str:
    text = " ".join(text.split())
    return text if len(text) <= limit else text[:limit]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("results_csv", type=Path)
    parser.add_argument("--manifest", type=Path)
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()

    with args.results_csv.open("r", encoding="utf-8", newline="") as f:
        rows = list(csv.DictReader(f))

    by_language: dict[str, list[dict[str, str]]] = defaultdict(list)
    by_domain: dict[tuple[str, str], list[dict[str, str]]] = defaultdict(list)
    for row in rows:
        by_language[row.get("language", "")].append(row)
        by_domain[(row.get("language", ""), row.get("domain", ""))].append(row)

    dataset_label = " + ".join(
        f"{len(by_language[language])} {language}" for language in sorted(by_language)
    ) or f"{len(rows)} rows"

    lines = [
        f"# Streaming ASR Android Benchmark ({dataset_label})",
        "",
        "Runtime: Android instrumentation test `StreamingAsrFullBenchmarkTest`.",
        f"Dataset: {dataset_label} real samples normalized to WAV for Android.",
        "Method: feed each WAV into `StreamingAsrSession` in 100 ms chunks; record partial/final events, transcript, latency, RTF, RAM, WER, and CER.",
        "",
        "Artifacts:",
        f"- `{args.results_csv.name}`",
    ]
    if args.manifest:
        lines.append(f"- `{args.manifest.name}`")
    lines.extend(
        [
            "- `transcripts/` per-sample streaming event logs",
            "",
            "## Summary",
            "",
            "| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg wall RTF | Avg inference RTF | Avg wall ms | Avg first event ms | Avg final events | Avg RAM MB |",
            "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
            summarize_group("ALL", rows),
        ]
    )
    for language in sorted(by_language):
        lines.append(summarize_group(language, by_language[language]))

    lines.extend(["", "## Domain Breakdown", ""])
    lines.append("| Language | Domain | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Median CER | Avg inference RTF |")
    lines.append("|---|---|---:|---:|---:|---:|---:|---:|---:|")
    for (language, domain), group_rows in sorted(by_domain.items()):
        blanks = sum(1 for row in group_rows if not row.get("transcript", "").strip())
        blank_pct = blanks * 100.0 / len(group_rows) if group_rows else 0.0
        wers = [as_float(row, "wer") for row in group_rows]
        cers = [as_float(row, "cer") for row in group_rows]
        rtfs = [as_float(row, "rtf_inference") for row in group_rows]
        lines.append(
            f"| {language} | {domain} | {len(group_rows)} | {blanks} ({blank_pct:.1f}%) | "
            f"{fmt(avg(wers))} | {fmt(med(wers))} | {fmt(avg(cers))} | {fmt(med(cers))} | {fmt(avg(rtfs))} |"
        )

    errors = [row for row in rows if row.get("error", "").strip()]
    lines.extend(["", "## Key Findings", ""])
    lines.append(f"- Execution rows: {len(rows)}; recorded row errors: {len(errors)}.")
    for language in sorted(by_language):
        group_rows = by_language[language]
        blanks = sum(1 for row in group_rows if not row.get("transcript", "").strip())
        lines.append(f"- {language} blank transcripts: {blanks}/{len(group_rows)}.")

    worst = sorted(
        [row for row in rows if as_float(row, "wer") is not None],
        key=lambda row: as_float(row, "wer") or 0.0,
        reverse=True,
    )[:10]
    lines.extend(
        [
            "",
            "## Worst WER Samples",
            "",
            "| Language | Audio | Domain | WER | CER | Partial events | Final events | Transcript preview | Reference preview |",
            "|---|---|---|---:|---:|---:|---:|---|---|",
        ]
    )
    for row in worst:
        lines.append(
            f"| {row.get('language', '')} | `{row.get('audio_file', '')}` | {row.get('domain', '')} | "
            f"{row.get('wer', '')} | {row.get('cer', '')} | {row.get('partial_events', '')} | {row.get('final_events', '')} | "
            f"{preview(row.get('transcript', ''))} | {preview(row.get('reference_text', ''))} |"
        )

    out = args.out or args.results_csv.with_name("summary.md")
    out.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
