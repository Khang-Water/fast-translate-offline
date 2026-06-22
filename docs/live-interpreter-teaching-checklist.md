# Live Interpreter Teaching Checklist

## Current Understanding To Verify

- [ ] Explain why the old flow behaved like push-to-talk: the button started one turn, and silence called `stopAndProcess()`.
- [ ] Explain the debug log root cause: ASR/MT/TTS completed, but the deferred TTS audio stayed buffered because the active turn never ended.
- [ ] Explain why raw mic-level silence is only a fallback: room noise, device routing, or playback leakage can keep amplitude above threshold.
- [ ] Explain the current two-button UI:
  - [ ] Live Session button uses the conversation icon and toggles continuous interpreting.
  - [ ] Push-To-Talk button uses the mic icon and captures only while held.
  - [ ] Both modes share ASR/MT/TTS, but they do not share playback timing.
- [ ] Explain the new distinction between a live interpreter session and a single spoken utterance.
- [ ] Explain the three important branches:
  - [ ] Tap Live Session while inactive: start the session and show the pause icon.
  - [ ] Pause long enough while speaking: finalize only the current utterance, then translate and speak back.
  - [ ] Tap Live Session while active: stop the whole interpreter session.
- [ ] Explain why TTS must be gated by `interpreterActive`, so stopping the session does not produce more speech.
- [ ] Explain why barge-in/interruption was removed: playback should not stop when the user starts talking.
- [ ] Explain the continuous loop: ASR final releases playback, the mic keeps recording, and later finalized answers queue behind current playback.
- [ ] Explain the async race: a previous MT/TTS result can finish after the user has already started the next utterance.
- [ ] Explain why the app should not clear translated output when the next partial ASR arrives.
- [ ] Explain the new UI contract: never render source ASR text in the main display.
- [ ] Explain why each released ASR segment has an id, so late translations from older segments cannot overwrite the newest visible translation.
- [ ] Explain why the app clears the visible translation before queueing MT/TTS for the newly released segment.
- [ ] Explain how to read the debug console:
  - [ ] Workflow timeline shows session/capture/release/MT-TTS/UI state transitions.
  - [ ] Raw ASR events show partial/final recognizer output and semantic final reasons.
  - [ ] Turn cards show completed ASR->MT->TTS results and stage latencies.
- [ ] Explain why ASR/semantic VAD final events are now the primary turn boundary.
- [ ] Explain the main edge cases:
  - [ ] Stop during recording.
  - [ ] Stop during TTS playback.
  - [ ] User speaks while TTS is playing.
  - [ ] No user speech after TTS finishes.
- [ ] Explain why live direction swap is different from picker language changes: swap reverses an already-resident pair, while pickers may need model reload/reset.
- [ ] Explain why live swap must discard the current unfinished ASR partial instead of calling `finish()`: the old-language fragment must not become a final MT/TTS turn.
- [ ] Explain why stale queued MT/TTS work needs a generation guard: async old-direction work can finish after the UI already shows the reversed direction.
- [ ] Explain why `transcriptHistory` survives hotswap but live ASR and per-segment scratch state reset.

## Quiz Prompts For The Session

- [ ] In your own words: what is the difference between "session active" and "turn active"?
- [ ] Why should silence not set `interpreterActive = false`?
- [ ] What should happen if the user talks while the app is speaking?
- [ ] Why does the app need both a Live Session button and a Push-To-Talk button?
- [ ] Why should the deferred sink not reset when the user starts the next utterance?
- [ ] During live swap, why is `discard()` safer than `finish()`?
- [ ] What state should survive a live swap, and what state must be cleared?
