# TTS Benchmark

Benchmark scope: desktop synthesis test for sherpa-onnx Piper voices.

| Language | Voice | Rows | UTMOS mean | RTF mean | TTFA mean |
|---|---|---:|---:|---:|---:|
| EN | `en_US-ryan-medium` | 60 | 4.2413 | 0.0869 | 283.20 ms |
| VI | `vi_VN-vais1000-medium` | 70 | 2.2170 | 0.0852 | 255.25 ms |

## Reading

- Both voices synthesize much faster than real time.
- EN scores high under UTMOS.
- VI scores lower, but UTMOS is language-agnostic and may penalize Vietnamese
  tonal/prosody patterns unfairly.
- Manual listening review is still required for final voice quality.

## Gaps

- UTMOS is predicted MOS, not human MOS.
- This does not measure speaker playback latency.
- This does not verify pronunciation against text.

## Reproduce

```bash
python scripts/prepare_tts_benchmark_data.py
python scripts/tts_benchmark_desktop.py --manifest benchmark/manifests/tts_manifest.csv --model-dir app/src/main/assets/models/tts --out benchmark/results/tts_results_utmos.csv --lang all --utmos
python scripts/build_tts_benchmark_viewer.py
```
