# TTS Benchmark Report

## Scope

Benchmark isolates desktop TTS synthesis for Sherpa-ONNX Piper/VITS voices:

- EN: `en_US-ryan-medium.onnx`
- VI: `vi_VN-vais1000-medium.onnx`
- Corpus: 130 text rows, 60 EN and 70 VI
- Results CSV: `benchmark/results/tts_results_utmos.csv`
- Review UI: `benchmark/results/tts_benchmark_viewer.html`

The benchmark measures synthesis performance, first-audio latency through the Sherpa callback path, and predicted audio quality with UTMOS.

## Metrics

| Metric | Meaning |
| --- | --- |
| `model_load_ms` | Time to initialize the first TTS engine per language. |
| `synthesis_ms` | Time from generate call to returned audio. |
| `audio_ms` | Generated audio duration. |
| `rtf` | Real-time factor: `synthesis_ms / audio_ms`; lower is faster. |
| `ttfa_ms` | Time to first callback chunk, used as streaming first-audio latency. |
| `throughput_chars_per_sec` | Text characters synthesized per second. |
| `throughput_words_per_sec` | Words synthesized per second. |
| `utmos_score` | UTMOS predicted MOS, roughly on a 1 to 5 quality scale. |

## Results Summary

| Language | Rows | UTMOS mean | UTMOS min | UTMOS max | RTF mean | TTFA mean |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| EN | 60 | 4.2413 | 2.9878 | 4.4671 | 0.0869 | 283.20 ms |
| VI | 70 | 2.2170 | 1.3450 | 3.4106 | 0.0852 | 255.25 ms |

All 130 rows completed with `status=ok`. All rows have non-empty `ttfa_ms` and `utmos_score`.

## UTMOS By Domain

| Language | Domain | UTMOS mean |
| --- | --- | ---: |
| EN | abbreviations | 4.3513 |
| EN | compound | 4.2944 |
| EN | general | 4.3170 |
| EN | numbers | 4.2528 |
| EN | proper_names | 4.3155 |
| EN | punctuation | 3.9169 |
| VI | abbreviations | 2.1645 |
| VI | compound | 2.2138 |
| VI | general | 2.3916 |
| VI | numbers | 2.2276 |
| VI | proper_names | 2.3156 |
| VI | punctuation | 2.2224 |
| VI | vi_tones | 1.9836 |

## Interpretation

EN scores high under UTMOS, with most domains above 4.2. VI scores much lower, especially `vi_tones`. This should not be treated as a direct EN vs VI voice ranking without listening review because the current UTMOS model is language-agnostic: it receives only waveform audio, not language or text. It may penalize Vietnamese tonal/prosody patterns that are underrepresented in its training distribution.

RTF is below 0.1 on average for both languages, so synthesis is much faster than real time on this desktop run. TTFA is measured from the first Sherpa callback chunk, so the benchmark does exercise the streaming callback path. It does not yet measure player-side latency, chunk gap jitter, playback underruns, or end-to-end audio-device latency.

## Known Gaps

- UTMOS is a predicted MOS model, not human MOS.
- UTMOS does not verify whether text was pronounced correctly.
- Vietnamese quality needs manual listening review from the HTML viewer.
- Streaming metrics should be extended with `chunk_count`, `first_chunk_ms`, `mean_chunk_gap_ms`, and `max_chunk_gap_ms` if UX streaming behavior is the target.
- ASR-backcheck can be added later to estimate intelligibility and text faithfulness, but it will depend on ASR quality.

## Repro

```powershell
python scripts/prepare_tts_benchmark_data.py
python scripts/tts_benchmark_desktop.py `
  --manifest benchmark/manifests/tts_manifest.csv `
  --model-dir app/src/main/assets/models/tts `
  --out benchmark/results/tts_results_utmos.csv `
  --lang all `
  --utmos
python scripts/build_tts_benchmark_viewer.py
```
