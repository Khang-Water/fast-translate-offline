# ASR Benchmark Protocol

This is the production benchmark protocol for the current app.

## Scope

- ASR path: `StreamingAsrSession` only.
- Network: disabled on Android device/emulator before execution.
- Dataset: 300 EN + 300 VI local WAV samples.
- Metrics: WER, CER, blank transcript rate, wall RTF, inference RTF, first event latency, final event count, RAM.
- Artifacts: result CSV, manifest copy, per-sample transcript event logs, Markdown summary.

## Standard Run

1. Prepare or reuse:
   - `benchmark/manifests/streaming_asr_android_300x2_manifest.csv`
   - `benchmark/data/streaming_asr_android_300x2/`
2. Push manifest as `manifest.csv` and all WAVs into:
   - `/sdcard/Android/data/com.example.translationapp/files/streaming_benchmark/`
3. Disable network:
   - `adb shell svc wifi disable`
   - `adb shell svc data disable`
4. Run:
   - `StreamingAsrFullBenchmarkTest`
5. Pull:
   - `streaming_asr_full_results.csv`
   - `transcripts/`
6. Summarize with:
   - `scripts/summarize_streaming_asr_results.py`

## Current Baseline

Latest accepted baseline:

`benchmark/results/streaming_asr_android_300x2_padding_20260606_114952/summary.md`

| Split | Rows | Blank transcripts | Avg WER | Median WER | Avg CER | Avg inference RTF |
|---|---:|---:|---:|---:|---:|---:|
| ALL | 600 | 46 (7.7%) | 0.3341 | 0.2500 | 0.2912 | 0.1148 |
| EN | 300 | 46 (15.3%) | 0.4549 | 0.4000 | 0.3913 | 0.1259 |
| VI | 300 | 0 (0.0%) | 0.2134 | 0.1806 | 0.1911 | 0.1036 |

## Acceptance Notes

- VI is acceptable for the current local model: 0/300 blank transcripts.
- EN is functional but still not production-quality across all domains: 46/300 blank transcripts.
- EN read-speech domains are strong; EN failures remain concentrated in multilingual/out-of-domain and dirty validation domains.
- Future EN quality work should benchmark another local streaming EN model artifact against this same protocol.
