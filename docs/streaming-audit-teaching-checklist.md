# Streaming Pipeline Audit — Teaching Checklist (2026-06-11)

Audit scope: workflow end-to-end, semantic VAD, ASR/TTS streaming, warmup, boundary word loss.

## Findings + fixes (verify understanding of each)

### 1. Boundary word loss (nuốt chữ ở biên) — `SherpaOnlineStreamingRecognizer.reset()`
- [ ] WHY: old reset = `stream.release()` + `createStream()` → drops audio frames buffered in the
      feature pipeline but not yet decoded (zipformer decodes in ~640ms chunks) + encoder left-context.
      Every segment finalize (esp. MaxSegment mid-speech) could eat up to ~0.6s of speech.
- [ ] FIX: sherpa's `recognizer.reset(stream)` — clears hypothesis + endpoint state, KEEPS buffered audio.
      Stream recreate only after `inputFinished()` (stream poisoned, flag `inputDone`).

### 2. MaxSegment false trigger — `StreamingSegmentController`
- [ ] WHY: `segmentStartMs` was set at PREVIOUS finalize. Silence gap between segments counted
      toward `maxSegmentMs` (6s) → first sentence after a pause cut immediately, mid-speech.
- [ ] FIX: `if (!hasPartial) segmentStartMs = nowMs` at first text of segment.
      Bonus: `mtSignal.startMs` now = real speech start.

### 3. Semantic VAD was completely OFF on this checkout
- [ ] WHY: `turn_detector/vi/` had only `.gitkeep` (setup script never run here) and
      `models/punctuation/vi/vibert-capu.int8.onnx` doesn't exist anywhere public (author-local export).
      `NamoTurnDetector.isAvailable()` required BOTH → silent fallback to silence rules.
- [ ] FIX: ran `setup-turn-detector.sh` (model_int8.onnx now in assets, 130MB);
      `isAvailable()` relaxed to detector-only (capu restorer already failure-safe passthrough);
      `setup-all-models.sh` now warns when capu missing.
- [ ] UNDERSTAND: guard-only design — detector can only DELAY finalize (hold incomplete utterance
      ≤1.2s extra), never finalize early.

### 4. TTS warmup dead code
- [ ] WHY: `warmUpTtsInBackground()` existed but was never called (old comment feared native aborts).
      First spoken turn paid asset copy (~60MB) + ORT init + cold synth.
- [ ] FIX: wired in `onCreate`. Safe now because `buildEngine()` loads VI/ZH with cpu provider
      (aborts came from xnnpack on those voices); EN keeps xnnpack with cpu fallback.

### 5. Double-press race (push-to-talk)
- [ ] WHY: between ACTION_UP and `setMicProcessing()` the FAB is still enabled → second ACTION_DOWN
      starts a new session sharing the SAME cached recognizer while `finish()` still runs → interleaved
      `reset`/`acceptPcm` corrupts both turns; `deferredSink.reset()` races previous consumer.
- [ ] FIX: `turnActive` flag — set at startRecording, cleared at `setMicRecording(false)`.

### 6. ZH TTS streaming cut mid-word — `TextSegmenter`
- [ ] WHY: sentence split needed `[.!?…]` + whitespace; clause cut only `,;:` + space. Chinese MT output
      (。，！？, no spaces) → hard cut at 20/160 chars, possibly inside a 2-hanzi word → mispronunciation.
- [ ] FIX: split after `。！？；` (no whitespace needed); clause boundary includes `，、：；`.

### 7. MT errors were SPOKEN aloud — `OnnxTranslator`
- [ ] WHY: `translateDirect` caught Exception → returned `MtResult("Error: ...")` → TTS read it;
      pivot leg2 even translated the error string.
- [ ] FIX: now throws; MainActivity consumer logs + toasts, segment skipped.

### 8. ZH segments stuck until button release
- [ ] WHY: `minFinalChars=8` counts hanzi → 好的/没问题 never finalized on endpoint.
- [ ] FIX: lang-aware default `defaultMinFinalChars(ZH)=4`.

### 9. Producer hang after player release — `StreamingAudioPlayer`
- [ ] WHY: `putQuiet` = blocking `queue.put`; after `release()` consumer dead → full queue blocks
      TTS synth thread forever.
- [ ] FIX: drop commands when `releasing` (Poison still allowed).

### 10. Stale on-disk models — `NamoTurnDetector` + `VibertCapuRestorer`
- [ ] WHY: copy-only-if-missing → updated asset never replaces filesDir copy (same bug OnnxTranslator
      already fixed). FIX: `.ver` size-marker guard, recopy on mismatch.

### 11. Test infra + stale tests
- [ ] `unitTests.isReturnDefaultValues = true` (Log.i crashed 4 orchestrator tests — pre-existing).
- [ ] 3 tests still asserted placeholder-MT era for VI↔ZH → updated to real-MT expectations.
- [ ] New: `TextSegmenterTest` (ZH), silence-gap + ZH-min-chars controller tests. All 84+ pass.

## Still-known limitations (not bugs, by design / out of scope)
- `MtContextBuffer` exists + tested but UNUSED in production path (MainActivity feeds raw segments
  straight to MT — comment says deliberate granularity choice).
- capu restorer absent → detector judges lowercase unpunctuated text (Namo's native use case, OK).
- MT decoder: greedy, no KV-cache, maxLen=128 tokens — fine for ≤6s segments.
- Endpoint with <minFinalChars text doesn't reset stream — text merges into next segment (intended).
