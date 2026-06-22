#!/usr/bin/env python3
"""Run desktop TTS benchmarks with the same Sherpa-ONNX Piper model files."""

from __future__ import annotations

import argparse
import csv
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import numpy as np


OUTPUT_FIELDS = [
    "language",
    "text_id",
    "text",
    "domain",
    "length_class",
    "char_count",
    "word_count",
    "model_load_ms",
    "synthesis_ms",
    "audio_ms",
    "rtf",
    "ttfa_ms",
    "throughput_chars_per_sec",
    "throughput_words_per_sec",
    "utmos_score",
    "sample_rate",
    "status",
    "error",
]


@dataclass
class TextSample:
    language: str
    text_id: str
    text: str
    domain: str
    length_class: str
    char_count: int
    word_count: int


def read_manifest(path: Path, lang_filter: str) -> list[TextSample]:
    wanted = lang_filter.upper()
    rows: list[TextSample] = []
    with path.open("r", encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            language = row["language"].strip().upper()
            if wanted != "ALL" and language != wanted:
                continue
            text = row["text"]
            rows.append(
                TextSample(
                    language=language,
                    text_id=row["text_id"],
                    text=text,
                    domain=row.get("domain", ""),
                    length_class=row.get("length_class", ""),
                    char_count=int(row.get("char_count") or len(text)),
                    word_count=int(row.get("word_count") or len(text.split())),
                )
            )
    return rows


def require_file(path: Path) -> None:
    if not path.exists():
        raise FileNotFoundError(str(path))


def voice_file(language: str) -> str:
    if language == "EN":
        return "en_US-amy-medium.onnx"
    if language == "VI":
        return "vi_VN-vais1000-medium.onnx"
    raise ValueError(f"Unsupported language: {language}")


def lang_dir(language: str, model_dir: Path) -> Path:
    return model_dir / ("vi" if language == "VI" else "en")


def make_tts_engine(language: str, model_dir: Path, num_threads: int) -> Any:
    try:
        import sherpa_onnx
    except ImportError as exc:
        raise RuntimeError("Missing dependency: pip install sherpa-onnx==1.13.2") from exc

    root = lang_dir(language, model_dir)
    model = root / voice_file(language)
    tokens = root / "tokens.txt"
    data_dir = root / "espeak-ng-data"
    require_file(model)
    require_file(tokens)
    if not data_dir.is_dir():
        raise FileNotFoundError(str(data_dir))

    config = sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(
            vits=sherpa_onnx.OfflineTtsVitsModelConfig(
                model=str(model),
                tokens=str(tokens),
                data_dir=str(data_dir),
            ),
            num_threads=num_threads,
            provider="cpu",
        ),
        max_num_sentences=1,
    )
    return sherpa_onnx.OfflineTts(config)


def warmup(tts: Any, language: str) -> None:
    seed = "xin chào" if language == "VI" else "hello"
    generate_full(tts, seed, sid=0, speed=1.0)


def audio_sample_rate(audio: Any, tts: Any) -> int:
    for name in ("sample_rate", "sampleRate"):
        value = getattr(audio, name, None)
        if value:
            return int(value)
    for name in ("sample_rate", "sampleRate"):
        value = getattr(tts, name, None)
        if callable(value):
            return int(value())
    raise ValueError("Unable to determine TTS sample rate")


def audio_samples(audio: Any) -> np.ndarray:
    samples = getattr(audio, "samples", None)
    if samples is None:
        raise ValueError("TTS result has no samples field")
    return np.asarray(samples, dtype=np.float32)


def generate_full(tts: Any, text: str, sid: int, speed: float) -> Any:
    return tts.generate(text=text, sid=sid, speed=speed)


def generate_with_callback(tts: Any, text: str, sid: int, speed: float, callback: Any) -> Any:
    if hasattr(tts, "generate_with_callback"):
        return tts.generate_with_callback(text=text, sid=sid, speed=speed, callback=callback)
    if hasattr(tts, "generateWithCallback"):
        return tts.generateWithCallback(text=text, sid=sid, speed=speed, callback=callback)
    return tts.generate(text=text, sid=sid, speed=speed, callback=callback)


def synthesize_timed(tts: Any, text: str, sid: int = 0, speed: float = 1.0) -> tuple[np.ndarray, int, float, str]:
    ttfa_ms: float | None = None
    start = time.perf_counter()

    def on_chunk(samples: Any, *_args: Any) -> int:
        nonlocal ttfa_ms
        if ttfa_ms is None:
            ttfa_ms = (time.perf_counter() - start) * 1000.0
        return 1

    try:
        audio = generate_with_callback(tts, text, sid=sid, speed=speed, callback=on_chunk)
    except TypeError:
        # Some Python wheels expose only non-streaming generate().
        audio = generate_full(tts, text, sid=sid, speed=speed)
    synthesis_ms = (time.perf_counter() - start) * 1000.0
    samples = audio_samples(audio)
    return samples, audio_sample_rate(audio, tts), synthesis_ms, f"{ttfa_ms:.2f}" if ttfa_ms is not None else ""


def load_utmos_predictor(enabled: bool, device: str = "cpu") -> Any | None:
    if not enabled:
        return None
    try:
        from utmos import UTMOSScore
        return UTMOSScore(device=device)
    except ImportError:
        try:
            from utmos_pytorch import UTMOSScoreTorch
        except ImportError:
            print("UTMOS unavailable: pip install utmos-pytorch torch", file=sys.stderr)
            return None
        return UTMOSScoreTorch(device=device, verbose=False)


def score_utmos(predictor: Any | None, samples: np.ndarray, sample_rate: int) -> str:
    if predictor is None:
        return ""
    try:
        import torch

        wav_np = samples.astype(np.float32, copy=False)
        wav = torch.from_numpy(wav_np).unsqueeze(0)
        try:
            score = predictor.score(wav, sr=sample_rate)
        except TypeError:
            if sample_rate != 16000:
                target_len = max(1, round(len(wav_np) * 16000 / sample_rate))
                source_x = np.linspace(0.0, 1.0, num=len(wav_np), endpoint=False)
                target_x = np.linspace(0.0, 1.0, num=target_len, endpoint=False)
                wav_np = np.interp(target_x, source_x, wav_np).astype(np.float32)
                wav = torch.from_numpy(wav_np).unsqueeze(0)
            score = predictor.score(wav)
        return f"{float(score):.4f}"
    except Exception as exc:
        print(f"UTMOS scoring failed: {exc}", file=sys.stderr)
        return ""


def save_audio_wav(out_dir: Path, language: str, text_id: str, samples: np.ndarray, sample_rate: int) -> None:
    try:
        import soundfile as sf
    except ImportError as exc:
        raise RuntimeError("Missing dependency for --save-audio: pip install soundfile") from exc

    out_dir.mkdir(parents=True, exist_ok=True)
    sf.write(str(out_dir / f"{language.lower()}_{text_id}.wav"), samples, sample_rate, subtype="PCM_16")


def format_ms(value: float) -> str:
    return f"{value:.2f}"


def format_rate(numerator: int, elapsed_ms: float) -> str:
    return f"{numerator / (elapsed_ms / 1000.0):.2f}" if elapsed_ms > 0 else ""


def base_row(sample: TextSample) -> dict[str, str | int]:
    return {
        "language": sample.language,
        "text_id": sample.text_id,
        "text": sample.text,
        "domain": sample.domain,
        "length_class": sample.length_class,
        "char_count": sample.char_count,
        "word_count": sample.word_count,
        "model_load_ms": "",
        "synthesis_ms": "",
        "audio_ms": "",
        "rtf": "",
        "ttfa_ms": "",
        "throughput_chars_per_sec": "",
        "throughput_words_per_sec": "",
        "utmos_score": "",
        "sample_rate": "",
        "status": "",
        "error": "",
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--model-dir", type=Path, default=Path("app/src/main/assets/models/tts"))
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--lang", choices=["en", "vi", "all"], default="all")
    parser.add_argument("--utmos", dest="utmos", action="store_true", default=True)
    parser.add_argument("--no-utmos", dest="utmos", action="store_false")
    parser.add_argument("--warmup", dest="warmup", action="store_true", default=True)
    parser.add_argument("--no-warmup", dest="warmup", action="store_false")
    parser.add_argument("--num-threads", type=int, default=2)
    parser.add_argument("--speed", type=float, default=1.0)
    parser.add_argument("--save-audio", type=Path)
    args = parser.parse_args()

    samples = read_manifest(args.manifest, args.lang)
    engines: dict[str, Any] = {}
    engine_errors: dict[str, str] = {}
    pending_model_load_ms: dict[str, str] = {}
    utmos_predictor = load_utmos_predictor(args.utmos)
    args.out.parent.mkdir(parents=True, exist_ok=True)

    with args.out.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=OUTPUT_FIELDS)
        writer.writeheader()
        for index, sample in enumerate(samples, start=1):
            row = base_row(sample)
            try:
                tts = engines.get(sample.language)
                if tts is None:
                    if sample.language in engine_errors:
                        raise RuntimeError(engine_errors[sample.language])
                    try:
                        start = time.perf_counter()
                        tts = make_tts_engine(sample.language, args.model_dir, args.num_threads)
                        pending_model_load_ms[sample.language] = format_ms((time.perf_counter() - start) * 1000.0)
                        engines[sample.language] = tts
                        if args.warmup:
                            try:
                                warmup(tts, sample.language)
                            except Exception as exc:
                                print(f"Warmup failed for {sample.language}: {exc}", file=sys.stderr)
                    except Exception as exc:
                        engine_errors[sample.language] = str(exc)
                        raise
                row["model_load_ms"] = pending_model_load_ms.pop(sample.language, "")

                samples_np, sample_rate, synthesis_ms, ttfa_ms = synthesize_timed(tts, sample.text, speed=args.speed)
                audio_ms = len(samples_np) * 1000.0 / sample_rate if sample_rate else 0.0
                if args.save_audio:
                    save_audio_wav(args.save_audio, sample.language, sample.text_id, samples_np, sample_rate)
                row.update(
                    {
                        "synthesis_ms": format_ms(synthesis_ms),
                        "audio_ms": format_ms(audio_ms),
                        "rtf": f"{synthesis_ms / audio_ms:.4f}" if audio_ms else "",
                        "ttfa_ms": ttfa_ms,
                        "throughput_chars_per_sec": format_rate(sample.char_count, synthesis_ms),
                        "throughput_words_per_sec": format_rate(sample.word_count, synthesis_ms),
                        "utmos_score": score_utmos(utmos_predictor, samples_np, sample_rate),
                        "sample_rate": sample_rate,
                        "status": "ok",
                        "error": "",
                    }
                )
                print(
                    f"[{index}/{len(samples)}] {sample.text_id} "
                    f"(synthesis_ms={row['synthesis_ms']}, rtf={row['rtf']})",
                    file=sys.stderr,
                )
            except Exception as exc:
                row.update({"status": "error", "error": str(exc)[:500]})
                print(f"[{index}/{len(samples)}] {sample.text_id} ERROR: {exc}", file=sys.stderr)
            writer.writerow(row)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
