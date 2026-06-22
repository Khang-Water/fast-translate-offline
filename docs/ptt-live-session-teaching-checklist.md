# Push-To-Talk vs Live Session Teaching Checklist

Purpose: track understanding for the fix that separates the Live Session button
from Push-To-Talk and keeps deferred TTS alive after mic release.

Legend:

- `[x]` covered in this session or in code.
- `[ ]` human still needs to restate, quiz, or debug back.

## Problem Understanding

- [x] Live Session and Push-To-Talk share the same ASR, MT, TTS, spoken-norm,
  and deferred playback pipeline.
- [x] Push-To-Talk did not lose model coverage; it lost playback because
  `activeCaptureGeneration` was cleared before the final segment consumer had
  finished MT/TTS.
- [x] Push-To-Talk also had a shutdown race: the final ASR event posted
  `segmentChannel.trySend(...)` to the UI thread, while the recorder coroutine
  could close the channel first.
- [x] Logcat showed the decisive line: `Pipeline: TTS skipped for VI->EN`.
  The TTS gate required `interpreterActive == true`, but PTT intentionally is
  not a Live Interpreter session.
- [x] Later logcat showed TTS did play, but too early: `StableText` finalized
  segment 0 while the user kept speaking segment 1, then speaker playback made
  mic chunks drop.
- [x] Live-session cut-off in the provided log came from `FinalReason.StableText`
  after roughly 500 ms without ASR text changes, not from semantic VAD.
- [x] Both buttons used the same mic icon, so the modes looked identical.
- [x] Push-To-Talk reused `setMicRecording()` and `updateMicLevel()`, so pressing
  the right button visually changed the left Live Session button.
- [ ] Human can restate why clearing a generation guard too early drops async
  results.
- [ ] Human can restate why "same model stack" does not imply "same playback
  timing".

## Solution Understanding

- [x] Add `CaptureMode` so UI state knows whether the active capture belongs to
  Live Session or Push-To-Talk.
- [x] Keep `activeCaptureGeneration` valid until after `segmentChannel` closes
  and the consumer `join()` finishes.
- [x] Queue MT/TTS synchronously from the ASR-final event so PTT tail segments
  cannot be lost during shutdown.
- [x] Make Push-To-Talk use the same ASR-final ASR/MT/TTS queue as Live Session,
  but buffer playback until button release and disable software AEC for PTT.
- [x] Allow `shouldSynthesizeTts()` when `activeCaptureMode == PTT`, so PTT can
  synthesize with the same target voice as Live without pretending to be Live.
- [x] Increase `DEFAULT_STABLE_TEXT_MS` from 500 ms to 750 ms to avoid cutting
  natural short pauses too early before TTS playback starts.
- [x] Keep Live Session idle while Push-To-Talk is held or processing.
- [x] Give Live Session `ic_conversation` and Push-To-Talk `ic_mic`.
- [ ] Human can explain why Push-To-Talk releases `DeferredAudioSink` on button
  up instead of playing during hold.
- [ ] Human can explain why the left button click is ignored while a PTT turn is
  active.

## Broader Context

- [x] Generation guards protect the live interpreter from stale ASR/MT/TTS work
  after swaps, stops, or canceled captures.
- [x] Deferred playback matters because PTT should capture first, then speak
  after the user releases the button.
- [ ] Human can connect UI independence to runtime safety: separate visual state
  prevents users from thinking Live Session was started.

## Quiz Bank

1. Open-ended: Why did Push-To-Talk translate text but sometimes not play TTS?
2. Multiple choice: Which object buffers PTT audio until release?
   - A. `DeferredAudioSink`
   - B. `StreamingAsrSession`
   - C. `OnnxTranslator`
3. Open-ended: Why must `activeCaptureGeneration` stay valid until
   `consumer.join()` finishes?
4. Multiple choice: Which button should change state during PTT?
   - A. Live Session
   - B. Push-To-Talk
   - C. Both buttons
5. Open-ended: Why is it unsafe to post `segmentChannel.trySend(...)` to the UI
   thread during PTT shutdown?
6. Open-ended: Why did `interpreterActive` block PTT TTS even though ASR and MT
   succeeded?
7. Open-ended: Why should PTT buffer synthesized audio until ACTION_UP instead
   of releasing playback on every `StableText` final?
8. Open-ended: Why did increasing `DEFAULT_STABLE_TEXT_MS` address the live
   cut-off log better than changing semantic VAD?
