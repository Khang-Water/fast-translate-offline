# Live Interpreter Playback Loop Checklist

## Current-State Addendum: 2026-06-18

- [x] `9ce16de` merged the multi-opus live interpreter line into `main`.
- [x] `3399e0e` added live direction hotswap: reverse direction can start inside
  a live session when the reverse flow is already resident.
- [x] Current speaker-route behavior is deliberately conservative: run WebRTC AEC
  to keep the filter warm, but drop mic chunks while TTS is actively playing
  because measured post-AEC speaker residual can look like real speech.
- [x] After speaker playback stops, the app uses a short RMS tail gate to cover
  buffered speaker output and room reverb.
- [x] Headphones remain the bypass case: there is no speaker-to-mic acoustic path,
  so mic chunks can pass through.
- [x] Low-memory ONNX options and inactive model release make resident reverse-flow
  preload viable for hotswap on smaller devices.

## Problem

- [ ] User speaks, ASR finalizes segment, app releases TTS playback.
- [ ] Previous design kept mic feeding ASR while TTS played.
- [ ] Phone speaker output can re-enter mic because there is no acoustic echo cancellation path here.
- [ ] ASR hears translated playback as new speech, queues MT/TTS again, then repeats.

## Branches Considered

- [ ] Full-duplex with no guard: fastest but causes playback feedback loop.
- [ ] Real echo cancellation: better UX, but needs audio-session/device-specific work and still fails on loud speaker playback.
- [ ] Half-duplex guard: pause/drop ASR input while app playback is active, then resume after a short hangover.

## Solution

- [ ] `DeferredAudioSink.onDone()` now stops playback at each released TTS segment boundary.
- [ ] `MainActivity` drops mic chunks before ASR while `player.isPlaying()` is true.
- [ ] `MainActivity` keeps dropping chunks for `350ms` after playback stops to cover speaker tail/room echo.
- [ ] Recorder stays alive, but playback audio no longer enters `StreamingAsrSession.acceptPcm`.

## Edge Cases

- [ ] TTS disabled: `player.isPlaying()` stays false, so mic is not suppressed.
- [ ] User stops session mid-playback: playback is interrupted and suppress timer is cleared.
- [ ] Next user can speak after TTS segment stops plus hangover.
- [ ] Multiple segments restart the same player cleanly: start, write, stop per released segment.

## Impact

- [ ] Removes self-triggering ASR/MT/TTS loop in live interpreter mode.
- [ ] Trades full-duplex overlap for safer half-duplex behavior.
- [ ] Keeps current streaming architecture and avoids adding fragile platform echo-cancel assumptions.

## Checkpoint Questions

- [ ] Why did the loop happen only when speaker playback could reach the microphone?
- [ ] Why must the mic chunk be dropped before `session.acceptPcm(...)`?
- [ ] Why does `onDone()` need to stop the player per segment?
- [ ] What UX tradeoff does half-duplex create?

## Mic Press Latency

- [ ] Loading screen used to warm streaming ASR only.
- [ ] First live mic session could still create/warm the optional final-rescore ASR recognizer.
- [ ] First real streaming decode could also pay native first-use cost.
- [ ] `AsrRegistry.warmUp(lang)` now primes streaming ASR and final-rescore ASR during loading.
- [ ] `AsrRegistry.isLoaded(lang)` now means session-ready, not streaming-only loaded.
- [ ] Real microphone hardware start can still take some device-dependent time; model cold work should no longer be on the tap path.

## Mic Press Latency Questions

- [ ] Why was “model loaded” misleading before this fix?
- [ ] Why is it better to pay final-rescore setup during the loading screen?
- [ ] Which delay can code reduce, and which delay is device/audio-stack cost?

## Software AEC / Barge-In Plan

- [x] Production path now enables software AEC with `SOFTWARE_AEC_ENABLED = true`.
- [x] `StreamingAudioPlayer` exposes a far-end tap from the consumer thread, right before `AudioTrack.write(...)`.
- [x] `EchoCanceller` owns the native AEC handle and bypasses safely when `libaec.so` is absent.
- [x] Mic chunks route through `processMicChunkForAsr(...)`: native AEC when enabled/active, old frame-drop gate otherwise.
- [x] Historical barge-in plan: cleaned speech above threshold for consecutive chunks interrupts TTS.
- [x] Current production stance: barge-in is disabled on speaker route; mic chunks
  are dropped while TTS is actively playing, then tail-gated after playback.
- [x] `DeferredAudioSink.cancelCurrentSegment()` drops remaining TTS chunks from the interrupted segment.
- [x] Native WebRTC APM is vendored for arm64 and linked into `libaec.so` through CMake.
- [ ] Device verification remains: no self-trigger, tail-gate threshold, headphone bypass,
  and whether a future barge-in mode is safe enough to re-enable.

## Software AEC Questions

- [ ] Why tap far-end right before `AudioTrack.write(...)` instead of at synth time?
- [ ] Why must the old frame-drop gate stay as fallback?
- [ ] Why is barge-in safe only after AEC has real ERLE/no-self-trigger verification?

## 2026-06-16 Bug Fixes

- [x] Crash root cause: UI thread called `finish()` while mic thread appended to `finalPcm`; `finalPcm.toShortArray()` iterated a mutating `ArrayList`.
- [x] Crash fix: guard `finalPcm` with one lock, snapshot before final-rescore, clear under same lock.
- [x] Regression test: `finishCanRaceWithFinalPcmAppend()` races `finish()` against `acceptPcm()`.
- [x] Barge-in root cause: when AEC was idle/headphone/native edge cases hit, code fell through to old playback drop gate, so mic chunks during TTS were still discarded.
- [x] Barge-in fix: when software AEC feature is enabled and native AEC is available, mic stays live during playback; AEC processes during playback window and raw passes otherwise.
- [x] Headphone fix: headphone route bypasses AEC/drop and keeps raw mic live.
- [x] Later production correction: speaker playback still drops mic chunks during
  active TTS because AEC residual level alone could not reliably separate echo
  from user speech on tested hardware.
- [ ] Device check: speak during TTS; verify `barge_in:interrupt` appears and TTS stops within ~250 ms.
