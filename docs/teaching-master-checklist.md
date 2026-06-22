# Teaching Master Checklist

Purpose: track the learner's demonstrated understanding across all `docs/*teaching-checklist.md` files.

Legend:
- `[x]` means you have already demonstrated this concept.
- `[ ]` means we still need to teach, restate, quiz, or debug it together.
- `Newbie explanation` gives the beginner version of the unchecked item.

## Source Checklists

- [ ] `docs/streaming-audit-teaching-checklist.md`
- [ ] `docs/live-interpreter-teaching-checklist.md`
- [ ] `docs/live-interpreter-loop-checklist.md`
- [ ] `docs/eac-debug-teaching-checklist.md`
- [ ] `docs/asr-tail-clipping-teaching-checklist.md`
- [ ] `docs/asr-parakeet-hybrid-teaching-checklist.md`
- [ ] `docs/capu-model-teaching-checklist.md`
- [ ] `docs/mt-tts-debug-teaching-checklist.md`
- [ ] `docs/debug-crash-teaching-checklist.md`
- [ ] `docs/startup-log-teaching-checklist.md`
- [ ] `docs/mt-manual-quality-teaching-checklist.md`
- [ ] `docs/codebase-evolution-teaching-checklist.md`
- [ ] `docs/ptt-live-session-teaching-checklist.md`

## Learning Path

### Stage 1: End-to-End Mental Model

- [x] Explain the app pipeline: mic -> ASR -> MT -> TTS -> speaker.
- [x] Explain why live interpreting is a loop, not a single push-to-talk turn.
- [ ] Explain why the app now has both a Live Session button and a Push-To-Talk button.
  - Newbie explanation: Live Session is for back-and-forth conversation where the app keeps listening between utterances. Push-To-Talk is for one intentional captured turn: hold to speak, release to hear the buffered translation. They use the same models, but their control and playback timing are different.
- [ ] Distinguish session active, turn active, capture generation, and playback active.
  - Newbie explanation: these are four different "state flags." Session active means the interpreter mode is on. Turn active means the user is currently speaking one utterance. Capture generation is an ID that says "this ASR/MT/TTS work belongs to this recording session." Playback active means the app is currently speaking audio through the speaker. Bugs happen when code treats these as the same thing.
- [ ] Distinguish `CaptureMode.LIVE` from `CaptureMode.PTT`.
  - Newbie explanation: `LIVE` means the capture belongs to the continuous interpreter loop and may use AEC/playback gating. `PTT` means the user is holding the push-to-talk button; TTS should be buffered until release and the Live Session button should not visually look active.
- [ ] Explain why stale async work can update UI or audio after stop/swap unless guarded.
  - Newbie explanation: ASR, translation, and TTS finish later, not instantly. If the user stops or changes language while old work is still running, that old work can come back late and write the wrong translation or play old audio. A generation/session guard lets the app ignore results from old work.
- [ ] Explain why `9ce16de` matters even though it is a merge commit.
  - Newbie explanation: a merge commit may not invent new code, but it changes where the code lives. After `9ce16de`, the live hotswap architecture is on `main`, so docs should treat it as the mainline product path.
- [ ] Explain why `5c499f3` is branch evidence, not current runtime behavior.
  - Newbie explanation: `git log --all` shows commits from every branch. A commit on `origin/multi-opus-copy` can teach us about an explored design without being part of the code running on current `main` or `multi-opus`.

### Stage 2: Streaming ASR Boundaries

- [ ] Explain why resetting/recreating a Sherpa stream could drop buffered speech.
  - Newbie explanation: streaming ASR does not process every audio sample immediately. Some audio is still inside the recognizer's internal buffer. If we destroy and recreate the stream too early, those buffered sounds disappear before the model can decode them.
- [ ] Explain why max-segment timing must start at the first speech partial, not the previous finalize.
  - Newbie explanation: the timer should measure how long the current spoken segment is. If it starts during silence after the previous segment, then the app thinks the new sentence is already old and may cut it too early.
- [ ] Explain why short ZH phrases need different min-final-char thresholds.
  - Newbie explanation: Chinese words often use fewer written characters than English or Vietnamese. A useful phrase like "hao de" may be only two Chinese characters. If the app waits for too many characters before finalizing, short Chinese replies get stuck.
- [ ] Explain why stop/release can clip tail phonemes and how recorder drain fixes it.
  - Newbie explanation: when the user releases the button, the last tiny sound of the final word may still be in the phone's audio buffer. If recording stops immediately, the app misses that tail. Draining a few extra reads lets the final sound reach ASR.
- [x] Explain why Parakeet/offline CTC is a final-rescore path, not a streaming partial replacement.

### Stage 3: Turn Detection, Normalization, And CAPU

- [ ] Explain semantic VAD's role versus raw silence detection.
  - Newbie explanation: raw silence detection asks "is the microphone quiet?" Semantic VAD asks "does this sentence sound complete?" A room can be noisy, and a speaker can pause mid-sentence, so meaning-based turn detection gives better boundaries.
- [ ] Explain why missing turn-detector/CAPU assets silently degrade behavior.
  - Newbie explanation: these model files live in app assets. If they are missing, the app may fall back to simpler rules instead of crashing. That makes the app run, but casing, punctuation, or turn detection becomes worse.
- [ ] Explain why CAPU assets plus Android decoder support are both required.
  - Newbie explanation: the model predicts labels, but Kotlin code must know how to apply those labels. Having the ONNX file alone is like having a dictionary in a language the app cannot fully read.
- [ ] Explain where casing-only restoration is used versus punctuation restoration.
  - Newbie explanation: sometimes the app wants only better capitalization before MT, because punctuation could change segmentation. Other paths, like turn detection, can use punctuation because punctuation helps decide whether a sentence is complete.
- [ ] Explain how normalization affects MT input and turn detection quality.
  - Newbie explanation: ASR often outputs spoken forms like "three fifteen" or lowercase text. Normalization turns that into cleaner written text like `3:15`. Cleaner text helps translation and helps the turn detector understand sentence boundaries.

### Stage 4: Playback Loop, AEC, And Barge-In

- [ ] Explain how TTS speaker output can re-enter the mic and self-trigger the pipeline.
  - Newbie explanation: the phone speaker plays the translation out loud. The microphone can hear that speaker audio and mistake it for the user speaking. Then the app translates its own voice again and can enter a loop.
- [ ] Compare full-duplex, half-duplex frame drop, and software AEC approaches.
  - Newbie explanation: full-duplex lets listening and speaking happen at the same time, but can echo. Half-duplex drops mic input while the app speaks, which is safer but prevents interruption. Software AEC tries to subtract speaker audio from mic audio so the user can interrupt while TTS plays.
- [ ] Explain why far-end audio is tapped near `AudioTrack.write`.
  - Newbie explanation: AEC needs the exact audio that is about to come out of the speaker. Tapping near `AudioTrack.write` gives the echo canceller the best copy of the sound that may leak into the mic.
- [ ] Explain fallback behavior when native AEC is unavailable.
  - Newbie explanation: if the native echo-canceller library is missing or fails, the app should not pretend barge-in is safe. It falls back to dropping mic frames during playback to avoid self-triggering.
- [ ] Explain the headphone route edge case.
  - Newbie explanation: with headphones, speaker audio usually does not leak into the mic. The app can keep the mic live instead of dropping frames or running AEC unnecessarily.

### Stage 5: MT And TTS Debugging

- [ ] Distinguish TTS generation from audible playback.
  - Newbie explanation: TTS generation means the model produced audio samples. Audible playback means those samples actually reached the phone speaker and had time to drain. Logs can show generation success even when playback is cut off.
- [ ] Explain why stale copied assets can hide fixes.
  - Newbie explanation: Android apps often copy model files from packaged assets into `filesDir`. If the app only copies files when missing, an old bad copy can stay there even after the APK contains a fixed model.
- [x] Explain why MT should throw/log errors instead of translating error strings.
- [x] Explain how pivot translation makes EN quality central to VI/ZH flows.
- [x] Explain why manual MT quality examples complement BLEU/latency.

### Stage 6: Startup, Warm-Up, And Memory

- [ ] Separate app-owned startup work from Android/system log noise.
  - Newbie explanation: logcat contains many lines from Android itself. We care most about lines caused by our app, like model loading, warm-up, ASR, MT, TTS, and crashes tied to our process.
- [ ] Explain why warm-up progress must count all real model loads.
  - Newbie explanation: if the loading screen says 100% but a hidden model still loads later, the first real interaction feels slow. Progress should include every expensive model task the app is actually doing.
- [ ] Explain why optional native TTS warm-up is dangerous at startup.
  - Newbie explanation: native model code can crash the whole app process. If TTS is optional, doing it during launch risks crashing before the user even needs speech.
- [ ] Explain why keeping both language directions resident can cause low-memory kills.
  - Newbie explanation: ASR, MT, TTS, CAPU, and turn detectors are large native models. Keeping both forward and reverse directions loaded can use too much memory, so Android may kill the app with signal 9 instead of giving a normal Kotlin exception.
- [x] Explain the tradeoff between cold direction swaps and lower memory usage.
- [ ] Explain why low-memory ORT options changed the hotswap tradeoff.
  - Newbie explanation: keeping both directions warm makes swaps fast, but it only works if model sessions do not keep growing native memory forever. Disabling ONNX Runtime arena growth for Java-side models helps memory return to the OS after each run.

## Learner Verification Log

- [ ] Stage 1 restatement received.
- [ ] Stage 1 quiz passed.
- [ ] Stage 2 restatement received.
- [ ] Stage 2 quiz passed.
- [ ] Stage 3 restatement received.
- [ ] Stage 3 quiz passed.
- [ ] Stage 4 restatement received.
- [ ] Stage 4 quiz passed.
- [ ] Stage 5 restatement received.
- [ ] Stage 5 quiz passed.
- [ ] Stage 6 restatement received.
- [ ] Stage 6 quiz passed.
