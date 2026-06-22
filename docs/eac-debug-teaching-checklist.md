# Integrated EAC Debug Teaching Checklist

## Problem Understanding

- [x] Explain why "TTS generated audio" and "audible playback" are separate stages.
- [x] Explain what should happen when language flow is swapped during an active session.
- [x] Explain why stale ASR/MT/TTS work can be dangerous after a flow swap or session stop.
- [x] Identify the log clues that distinguish a playback-route issue from a TTS-generation issue.

Current finding:

- TTS synthesis was completing and reporting metrics, but `StreamingAudioPlayer.stop()` could stop the `AudioTrack` immediately after chunks were written, before the queued speech drained to the output device.
- Language swap did not act as a capture boundary. Old ASR/MT/TTS work could still finish after the UI flow changed.
- `StreamingAsrSession.finish()` could race with PCM appends. The existing `finishCanRaceWithFinalPcmAppend` test represented this exact failure mode.

## Solution Understanding

- [x] Describe the root cause once confirmed in code.
- [x] Describe why the fix is scoped to the session/playback ownership boundary.
- [x] Describe the edge cases covered: active recording, in-flight MT/TTS, reversed language flow, stop-session cleanup.
- [x] Explain why the fix should not regress normal VI->EN or EN->VI playback.

Current solution:

- Normal TTS completion now drains written `AudioTrack` frames before stopping. Hard stop/barge-in still uses `interruptPlayback()`.
- Streaming captures now have a generation id. ASR events, MT work, and TTS sink callbacks are ignored when they belong to an old capture.
- Stop and language-flow changes invalidate the active capture and cancel the current deferred segment instead of forcing `finish()` from the UI thread.
- `StreamingAsrSession` serializes `prepare`, `acceptPcm`, `finish`, and `release` through one recognizer lock.
- Silence-to-playback handoff now targets 500-700 ms by using 500 ms Sherpa endpoint silence, 500 ms app stable-text fallback, 500 ms final-silence feed, and a 200 ms semantic hold cap.

## Broader Context

- [x] Explain how EAC changes the audio lifecycle compared with the older playback path.
- [x] Explain what app behavior this impacts: live translation, echo prevention, model warmup, and stop/swap lifecycle.
- [x] Explain what test or manual validation proves the fix.

Validation:

- `./gradlew compileDebugKotlin` passes.
- Targeted `StreamingAsrSessionTest` and `DeferredAudioSinkTest` pass.
- Targeted `StreamingSegmentControllerTest`, `StreamingAsrSessionTest`, and `DeferredAudioSinkTest` pass after the 500-700 ms handoff change.
- Full `testDebugUnitTest` still has unrelated expectation failures in `TtsVoiceConfigTest` and `ProductionAsrSurfaceTest`.

## Human Restatement

- [ ] Human restated her initial theory of the bug.
- [ ] Human explained the final bug in her own words.
- [ ] Human answered at least one edge-case question correctly.

## 2026-06-16 crash follow-up

- [ ] Human can explain why this crash was not a Kotlin `FATAL EXCEPTION`: logcat showed Android `lowmemorykiller` killed `com.example.translationapp` with signal 9.
- [ ] Human can explain why memory climbed: integrated EAC was keeping/prewarming multiple native ASR, MT, and TTS engines across both current and reverse language directions.
- [ ] Human can explain the fix: keep only the active flow resident by default: source ASR, forward MT, and target TTS.
- [ ] Human can explain the tradeoff: swapping direction may do more cold loading, but the app avoids foreground process death on low-memory phones.
- [ ] Human can verify the edge case: after reconnecting the device, install the fixed build, speak, swap language, and stop while watching that no `lowmemorykiller` line appears for `com.example.translationapp`.

## 2026-06-18 hotswap and memory update

- [x] `9ce16de` merged the `multi-opus` live interpreter architecture into `main`.
- [x] `3399e0e` changed the memory tradeoff: the app can keep the active pair and
  reverse pair resident for live hotswap when `isFlowResident()` proves the
  reverse flow is already warmed.
- [x] The new safety layer is `OrtSessionOptionsFactory.lowMemory()`: Java-side
  ONNX sessions disable CPU arena growth and memory-pattern reservation so long
  decoder runs do not permanently ratchet native memory upward.
- [x] Turn detectors can be released when inactive; they are large ONNX sessions
  and should not all remain resident without purpose.
- [ ] Human can explain the updated tradeoff: instant hotswap now depends on
  resident reverse-flow models, so memory must be controlled by low-memory ORT
  options and explicit inactive-session release, not only by avoiding preload.
