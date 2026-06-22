#!/usr/bin/env python3
"""Benchmark raw ASR MT signals against the rule-based MT context buffer.

The input is the Android streaming ASR benchmark artifact directory. The script
parses per-sample transcript logs, simulates the same buffer rules used in the
Android app, and writes machine-readable CSV plus a human Markdown summary.
"""

from __future__ import annotations

import argparse
import csv
import dataclasses
import datetime as dt
import json
import re
from collections import Counter, defaultdict
from pathlib import Path
from statistics import mean, median


MT_SIGNAL_RE = re.compile(
    r"^MT signal segment=(?P<segment>\d+) lang=(?P<lang>[A-Z]+) "
    r"startMs=(?P<start>\d+) endMs=(?P<end>\d+) text=(?P<text>.*)$"
)

EN_WEAK_ENDINGS = {
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "because",
    "be",
    "been",
    "being",
    "but",
    "did",
    "do",
    "does",
    "for",
    "from",
    "had",
    "has",
    "have",
    "if",
    "in",
    "is",
    "it",
    "not",
    "of",
    "on",
    "or",
    "that",
    "the",
    "there",
    "these",
    "this",
    "to",
    "was",
    "were",
    "what",
    "when",
    "where",
    "which",
    "who",
    "with",
}

VI_WEAK_ENDINGS = {
    "bằng",
    "bởi",
    "các",
    "cho",
    "của",
    "để",
    "đến",
    "hoặc",
    "khi",
    "là",
    "mà",
    "một",
    "này",
    "nếu",
    "những",
    "ở",
    "rằng",
    "thì",
    "trong",
    "và",
    "về",
    "với",
}


@dataclasses.dataclass(frozen=True)
class Signal:
    sample_id: str
    language: str
    segment_index: int
    start_ms: int
    end_ms: int
    text: str


@dataclasses.dataclass(frozen=True)
class OutputSegment:
    sample_id: str
    language: str
    text: str
    start_ms: int
    end_ms: int
    source_indexes: tuple[int, ...]
    source_end_ms: tuple[int, ...]
    reason: str


def words(text: str) -> list[str]:
    return [part for part in re.split(r"\s+", text.strip()) if part]


def word_count(text: str) -> int:
    return len(words(text))


def last_word(text: str) -> str:
    parts = words(text.strip().strip(".?!,;:"))
    return parts[-1].lower() if parts else ""


def has_sentence_end(text: str) -> bool:
    return text.rstrip().endswith((".", "?", "!"))


def weak_ending(text: str, language: str) -> bool:
    word = last_word(text)
    if not word:
        return False
    if language == "EN":
        return word in EN_WEAK_ENDINGS
    if language == "VI":
        return word in VI_WEAK_ENDINGS
    return False


def normalize_text(text: str) -> str:
    return re.sub(r"\s+", " ", text.strip())


def parse_signals(log_path: Path) -> list[Signal]:
    signals: list[Signal] = []
    sample_id = log_path.stem
    for line in log_path.read_text(encoding="utf-8").splitlines():
        match = MT_SIGNAL_RE.match(line)
        if not match:
            continue
        text = normalize_text(match.group("text"))
        if not text:
            continue
        signals.append(
            Signal(
                sample_id=sample_id,
                language=match.group("lang"),
                segment_index=int(match.group("segment")),
                start_ms=int(match.group("start")),
                end_ms=int(match.group("end")),
                text=text,
            )
        )
    return signals


def raw_outputs(signals: list[Signal]) -> list[OutputSegment]:
    return [
        OutputSegment(
            sample_id=signal.sample_id,
            language=signal.language,
            text=signal.text,
            start_ms=signal.start_ms,
            end_ms=signal.end_ms,
            source_indexes=(signal.segment_index,),
            source_end_ms=(signal.end_ms,),
            reason="RawAsrFinal",
        )
        for signal in signals
    ]


def simulate_buffer(
    signals: list[Signal],
    *,
    min_words: int,
    max_context_ms: int,
) -> list[OutputSegment]:
    outputs: list[OutputSegment] = []
    pending: list[Signal] = []

    def combined_text() -> str:
        return normalize_text(" ".join(signal.text for signal in pending))

    def drain(reason: str) -> None:
        nonlocal pending
        if not pending:
            return
        outputs.append(
            OutputSegment(
                sample_id=pending[0].sample_id,
                language=pending[0].language,
                text=combined_text(),
                start_ms=pending[0].start_ms,
                end_ms=pending[-1].end_ms,
                source_indexes=tuple(signal.segment_index for signal in pending),
                source_end_ms=tuple(signal.end_ms for signal in pending),
                reason=reason,
            )
        )
        pending = []

    for signal in signals:
        pending.append(signal)
        text = combined_text()
        duration_ms = pending[-1].end_ms - pending[0].start_ms
        if has_sentence_end(text):
            drain("SentenceEnd")
        elif max_context_ms > 0 and duration_ms >= max_context_ms:
            drain("MaxDuration")
        elif word_count(text) >= min_words and not weak_ending(text, signal.language):
            drain("ReadyContext")

    drain("UserStop")
    return outputs


def percentile(values: list[float], pct: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    idx = int(round((len(ordered) - 1) * pct / 100.0))
    return ordered[idx]


def avg(values: list[float]) -> float:
    return mean(values) if values else 0.0


def med(values: list[float]) -> float:
    return median(values) if values else 0.0


def segment_metrics(outputs: list[OutputSegment], raw_bad_source_indexes: set[tuple[str, int]]) -> dict[str, object]:
    counts_by_sample = Counter(output.sample_id for output in outputs)
    word_counts = [word_count(output.text) for output in outputs]
    durations = [output.end_ms - output.start_ms for output in outputs]
    grouped = [output for output in outputs if len(output.source_indexes) > 1]
    added_waits = [
        max(0, output.end_ms - min_source_end_ms(output))
        for output in outputs
        if len(output.source_indexes) > 1
    ]
    weak = [output for output in outputs if weak_ending(output.text, output.language)]
    short = [output for output in outputs if word_count(output.text) < 5]
    recovered_raw_bad = 0
    for output in grouped:
        for source_index in output.source_indexes:
            if (output.sample_id, source_index) in raw_bad_source_indexes:
                recovered_raw_bad += 1
    reason_counts = Counter(output.reason for output in outputs)
    sample_count = len(counts_by_sample)
    return {
        "samples_with_output": sample_count,
        "segments": len(outputs),
        "segments_per_sample_avg": avg(list(counts_by_sample.values())),
        "segments_per_sample_p95": percentile(list(counts_by_sample.values()), 95),
        "avg_words": avg(word_counts),
        "median_words": med(word_counts),
        "p95_words": percentile(word_counts, 95),
        "avg_duration_ms": avg(durations),
        "weak_ending_count": len(weak),
        "weak_ending_rate": len(weak) / len(outputs) if outputs else 0.0,
        "short_segment_count": len(short),
        "short_segment_rate": len(short) / len(outputs) if outputs else 0.0,
        "grouped_segment_count": len(grouped),
        "grouped_segment_rate": len(grouped) / len(outputs) if outputs else 0.0,
        "recovered_raw_bad_count": recovered_raw_bad,
        "avg_added_wait_ms": avg(added_waits),
        "p95_added_wait_ms": percentile(added_waits, 95),
        "reason_counts": dict(reason_counts),
    }


def min_source_end_ms(output: OutputSegment) -> int:
    return min(output.source_end_ms) if output.source_end_ms else output.end_ms


def bad_source_indexes(raw: list[OutputSegment]) -> set[tuple[str, int]]:
    bad = set()
    for output in raw:
        if weak_ending(output.text, output.language) or word_count(output.text) < 5:
            bad.add((output.sample_id, output.source_indexes[0]))
    return bad


def read_csv_rows(csv_path: Path) -> dict[str, dict[str, str]]:
    rows = {}
    with csv_path.open("r", encoding="utf-8-sig", newline="") as handle:
        for row in csv.DictReader(handle):
            audio_file = row["audio_file"]
            # Transcript log stems are prefixed with index/lang; audio_file is
            # still enough for joining by suffix when needed.
            rows[audio_file] = row
    return rows


def write_segments_csv(path: Path, outputs: list[OutputSegment], mode: str) -> None:
    with path.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(
            handle,
            fieldnames=[
                "mode",
                "sample_id",
                "language",
                "text",
                "start_ms",
                "end_ms",
                "duration_ms",
                "source_segment_indexes",
                "source_segment_count",
                "reason",
                "word_count",
                "weak_ending",
                "short_segment",
            ],
        )
        writer.writeheader()
        for output in outputs:
            writer.writerow(
                {
                    "mode": mode,
                    "sample_id": output.sample_id,
                    "language": output.language,
                    "text": output.text,
                    "start_ms": output.start_ms,
                    "end_ms": output.end_ms,
                    "duration_ms": output.end_ms - output.start_ms,
                    "source_segment_indexes": " ".join(str(i) for i in output.source_indexes),
                    "source_segment_count": len(output.source_indexes),
                    "reason": output.reason,
                    "word_count": word_count(output.text),
                    "weak_ending": weak_ending(output.text, output.language),
                    "short_segment": word_count(output.text) < 5,
                }
            )


def improvement(before: float, after: float) -> float:
    if before == 0:
        return 0.0
    return (before - after) / before


def fmt_pct(value: float) -> str:
    return f"{value * 100:.1f}%"


def fmt_num(value: object) -> str:
    if isinstance(value, float):
        return f"{value:.4f}"
    return str(value)


def markdown_table(headers: list[str], rows: list[list[object]]) -> str:
    lines = [
        "| " + " | ".join(headers) + " |",
        "| " + " | ".join("---" for _ in headers) + " |",
    ]
    for row in rows:
        lines.append("| " + " | ".join(str(cell) for cell in row) + " |")
    return "\n".join(lines)


def build_summary(
    *,
    source_dir: Path,
    output_dir: Path,
    per_lang: dict[str, dict[str, dict[str, object]]],
    all_raw: list[OutputSegment],
    all_buffered: list[OutputSegment],
    min_words: int,
    max_context_ms: int,
) -> str:
    all_metrics = {
        "raw": segment_metrics(all_raw, bad_source_indexes(all_raw)),
        "buffered": segment_metrics(all_buffered, bad_source_indexes(all_raw)),
    }
    lines = [
        "# MT context buffer benchmark",
        "",
        f"Date: {dt.datetime.now().strftime('%Y-%m-%d %H:%M:%S')}",
        f"Source artifact: `{source_dir}`",
        "",
        "## Scope",
        "",
        "- Compares raw ASR final MT signals against the rule-based MT context buffer.",
        "- Uses all available Android streaming transcript logs: 300 EN + 300 VI samples when present.",
        f"- Buffer config: minWords={min_words}, maxContextMs={max_context_ms}.",
        "- This benchmark measures sentence/context quality before MT, not MT model translation quality.",
        "",
        "## Top-level result",
        "",
    ]
    lines.append(
        markdown_table(
            [
                "Mode",
                "Segments",
                "Avg seg/sample",
                "Avg words",
                "Weak ending",
                "Short segment",
                "Grouped",
                "Avg added wait ms",
                "P95 added wait ms",
            ],
            [
                [
                    "Raw ASR final",
                    all_metrics["raw"]["segments"],
                    fmt_num(all_metrics["raw"]["segments_per_sample_avg"]),
                    fmt_num(all_metrics["raw"]["avg_words"]),
                    f"{all_metrics['raw']['weak_ending_count']} ({fmt_pct(all_metrics['raw']['weak_ending_rate'])})",
                    f"{all_metrics['raw']['short_segment_count']} ({fmt_pct(all_metrics['raw']['short_segment_rate'])})",
                    "-",
                    "-",
                    "-",
                ],
                [
                    "Buffered MT context",
                    all_metrics["buffered"]["segments"],
                    fmt_num(all_metrics["buffered"]["segments_per_sample_avg"]),
                    fmt_num(all_metrics["buffered"]["avg_words"]),
                    f"{all_metrics['buffered']['weak_ending_count']} ({fmt_pct(all_metrics['buffered']['weak_ending_rate'])})",
                    f"{all_metrics['buffered']['short_segment_count']} ({fmt_pct(all_metrics['buffered']['short_segment_rate'])})",
                    f"{all_metrics['buffered']['grouped_segment_count']} ({fmt_pct(all_metrics['buffered']['grouped_segment_rate'])})",
                    fmt_num(all_metrics["buffered"]["avg_added_wait_ms"]),
                    fmt_num(all_metrics["buffered"]["p95_added_wait_ms"]),
                ],
            ],
        )
    )
    weak_delta = improvement(
        all_metrics["raw"]["weak_ending_rate"],
        all_metrics["buffered"]["weak_ending_rate"],
    )
    short_delta = improvement(
        all_metrics["raw"]["short_segment_rate"],
        all_metrics["buffered"]["short_segment_rate"],
    )
    lines.extend(
        [
            "",
            "## Improvement summary",
            "",
            f"- Weak-ending rate changed from {fmt_pct(all_metrics['raw']['weak_ending_rate'])} to {fmt_pct(all_metrics['buffered']['weak_ending_rate'])} ({fmt_pct(weak_delta)} relative reduction).",
            f"- Short-segment rate changed from {fmt_pct(all_metrics['raw']['short_segment_rate'])} to {fmt_pct(all_metrics['buffered']['short_segment_rate'])} ({fmt_pct(short_delta)} relative reduction).",
            f"- Buffered output grouped {all_metrics['buffered']['grouped_segment_count']} MT inputs from multiple ASR final segments.",
            f"- Average added context wait for grouped outputs: {fmt_num(all_metrics['buffered']['avg_added_wait_ms'])} ms; p95: {fmt_num(all_metrics['buffered']['p95_added_wait_ms'])} ms.",
            "",
            "## Per-language result",
            "",
        ]
    )
    for lang in sorted(per_lang):
        raw = per_lang[lang]["raw"]
        buffered = per_lang[lang]["buffered"]
        lines.extend(
            [
                f"### {lang}",
                "",
                markdown_table(
                    [
                        "Mode",
                        "Segments",
                        "Avg seg/sample",
                        "Avg words",
                        "Median words",
                        "P95 words",
                        "Weak ending",
                        "Short segment",
                        "Grouped",
                        "Reasons",
                    ],
                    [
                        [
                            "Raw",
                            raw["segments"],
                            fmt_num(raw["segments_per_sample_avg"]),
                            fmt_num(raw["avg_words"]),
                            fmt_num(raw["median_words"]),
                            fmt_num(raw["p95_words"]),
                            f"{raw['weak_ending_count']} ({fmt_pct(raw['weak_ending_rate'])})",
                            f"{raw['short_segment_count']} ({fmt_pct(raw['short_segment_rate'])})",
                            "-",
                            "-",
                        ],
                        [
                            "Buffered",
                            buffered["segments"],
                            fmt_num(buffered["segments_per_sample_avg"]),
                            fmt_num(buffered["avg_words"]),
                            fmt_num(buffered["median_words"]),
                            fmt_num(buffered["p95_words"]),
                            f"{buffered['weak_ending_count']} ({fmt_pct(buffered['weak_ending_rate'])})",
                            f"{buffered['short_segment_count']} ({fmt_pct(buffered['short_segment_rate'])})",
                            f"{buffered['grouped_segment_count']} ({fmt_pct(buffered['grouped_segment_rate'])})",
                            json.dumps(buffered["reason_counts"], ensure_ascii=False),
                        ],
                    ],
                ),
                "",
            ]
        )
    lines.extend(
        [
            "## Output files",
            "",
            f"- `{output_dir / 'raw_mt_segments.csv'}`",
            f"- `{output_dir / 'buffered_mt_segments.csv'}`",
            f"- `{output_dir / 'metrics.json'}`",
            "",
            "## Interpretation",
            "",
            "- A useful buffer should reduce weak endings and very short MT inputs while keeping added wait bounded.",
            "- Grouped outputs are the clearest evidence that context previously split across ASR final segments is now sent to MT together.",
            "- If weak-ending or short-segment rates remain high, tune minWords, weak-ending dictionaries, or maxContextMs and rerun this same benchmark.",
        ]
    )
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--source",
        type=Path,
        default=Path("benchmark/results/streaming_asr_android_300x2_padding_20260606_114952"),
    )
    parser.add_argument("--output", type=Path, default=None)
    parser.add_argument("--min-words", type=int, default=7)
    parser.add_argument("--max-context-ms", type=int, default=10_000)
    args = parser.parse_args()

    source_dir: Path = args.source
    transcripts_dir = source_dir / "transcripts"
    if not transcripts_dir.is_dir():
        raise SystemExit(f"transcripts directory not found: {transcripts_dir}")

    output_dir = args.output or Path(
        "benchmark/results/mt_context_buffer_"
        + dt.datetime.now().strftime("%Y%m%d_%H%M%S")
    )
    output_dir.mkdir(parents=True, exist_ok=True)

    all_raw: list[OutputSegment] = []
    all_buffered: list[OutputSegment] = []
    per_lang_raw: dict[str, list[OutputSegment]] = defaultdict(list)
    per_lang_buffered: dict[str, list[OutputSegment]] = defaultdict(list)

    for log_path in sorted(transcripts_dir.glob("*.log")):
        signals = parse_signals(log_path)
        if not signals:
            continue
        raw = raw_outputs(signals)
        buffered = simulate_buffer(
            signals,
            min_words=args.min_words,
            max_context_ms=args.max_context_ms,
        )
        all_raw.extend(raw)
        all_buffered.extend(buffered)
        language = signals[0].language
        per_lang_raw[language].extend(raw)
        per_lang_buffered[language].extend(buffered)

    raw_bad = bad_source_indexes(all_raw)
    per_lang = {}
    for lang in sorted(set(per_lang_raw) | set(per_lang_buffered)):
        per_lang[lang] = {
            "raw": segment_metrics(per_lang_raw[lang], raw_bad),
            "buffered": segment_metrics(per_lang_buffered[lang], raw_bad),
        }

    write_segments_csv(output_dir / "raw_mt_segments.csv", all_raw, "raw")
    write_segments_csv(output_dir / "buffered_mt_segments.csv", all_buffered, "buffered")
    metrics = {
        "source": str(source_dir),
        "min_words": args.min_words,
        "max_context_ms": args.max_context_ms,
        "all": {
            "raw": segment_metrics(all_raw, raw_bad),
            "buffered": segment_metrics(all_buffered, raw_bad),
        },
        "per_language": per_lang,
    }
    (output_dir / "metrics.json").write_text(
        json.dumps(metrics, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )
    summary = build_summary(
        source_dir=source_dir,
        output_dir=output_dir,
        per_lang=per_lang,
        all_raw=all_raw,
        all_buffered=all_buffered,
        min_words=args.min_words,
        max_context_ms=args.max_context_ms,
    )
    (output_dir / "summary.md").write_text(summary, encoding="utf-8")
    print(output_dir)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
