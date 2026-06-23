# ASR

ASR converts microphone PCM into text before translation.

## Runtime

- Engine: sherpa-onnx Android streaming ASR.
- Code: `app/src/main/java/com/example/translationapp/feature_asr/`.
- Contract: `AsrEngine` in `app/src/main/java/com/example/translationapp/engine/Engines.kt`.
- Input: mono PCM, normally 16 kHz.
- Output: transcript plus latency metrics.

ASR does not call MT or TTS directly. The app pipeline owns orchestration.

## Models

| Language | Model family | Notes |
|---|---|---|
| EN | Zipformer streaming ASR | Int8 model from sherpa-onnx model zoo. |
| VI | Zipformer RNNT streaming ASR | Main demo target. |
| ZH | Zipformer2 streaming ASR | Uses int8 encoder/joiner with standard decoder. |

Run setup before building:

```bash
bash scripts/setup-asr-models.sh
```

## Flow

```text
AudioRecord -> StreamingAsrSession -> StreamingSegmentController -> transcript
```

Long recordings are fed in small chunks. Endpoint events split final segments.
Metrics are logged for partial/final text, latency, and real-time factor.

## Smoke Check

Use the ASR demo screen `Smoke` button after models are installed.

Expected result:

- transcript is non-empty
- latency and RTF appear in metrics
- airplane mode still works

## Known Limits

- English quality still needs more model A/B before production claims.
- WAV import accepts only PCM16 mono 16 kHz.
- Benchmarks without reference transcripts must be marked for manual review.
