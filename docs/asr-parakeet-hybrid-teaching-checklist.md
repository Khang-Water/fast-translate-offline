# ASR Parakeet Hybrid Teaching Checklist

## Problem
- [ ] Explain why replacing the streaming recognizer directly with Parakeet CTC would break live partial workflow.
- [ ] Explain current EN streaming role: fast partials in both Live Session and
  Push-To-Talk capture modes.
- [ ] Explain Parakeet role: optional better final transcript at segment/capture
  finalization, not a replacement for live partials.

## Solution
- [ ] Keep existing online transducer recognizer for streaming partial ASR.
- [ ] Store PCM chunks for the current segment/capture only when an offline final recognizer is available.
- [ ] On `finish()`, run Parakeet offline CTC over the captured utterance.
- [ ] Emit Parakeet final text through the same final ASR event path, so MT/TTS workflow stays unchanged.
- [ ] Rescore every final reason (`Endpoint`, `StableText`, `MaxSegment`, `Flush`) before emitting the event.
- [ ] Update both `StreamingAsrEvent.text` and `MtInputSignal.text`; otherwise UI may improve but MT still receives stale streaming text.
- [ ] Use streaming final text when Parakeet assets are missing or Parakeet returns blank/fails.
- [ ] Clear captured PCM whenever a segment finalizes, so Parakeet only rescans the unfinalized tail segment.
- [ ] Keep VI/ZH behavior unchanged except semantic turn detector availability.

## Semantic VAD
- [ ] VI uses `NamoTurnDetector`.
- [ ] ZH uses `ChineseHeuristicTurnDetector`.
- [ ] EN now uses `EnglishHeuristicTurnDetector`.
- [ ] Heuristic detectors only delay incomplete turns; they do not replace ASR.

## Assets
- [ ] EN streaming assets stay in `models/asr_streaming/en`.
- [ ] EN Parakeet final assets live in `models/asr_offline/en`.
- [ ] VI Zipformer offline final assets live in `models/asr_offline/vi`.
- [ ] `scripts/setup-asr-models.sh` downloads `model.int8.onnx` and `tokens.txt`.
- [ ] `scripts/setup-asr-models.sh` downloads VI offline `encoder.int8.onnx`, `decoder.onnx`, `joiner.int8.onnx`, `tokens.txt`, and `bpe.model`.

## Verification
- [ ] Confirm live partials still update while holding the button.
- [ ] Confirm release final text logs `ASR final-rescore lang=EN`.
- [ ] Test `is finished`, `Tomorrow.`, and full EN->VI translation.
- [ ] Compare final latency with and without Parakeet assets.
