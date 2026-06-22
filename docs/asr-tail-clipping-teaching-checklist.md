# ASR Tail Clipping Teaching Checklist

## Problem
- [ ] Explain why releasing push-to-talk can lose the final phonemes of the last word.
- [ ] Explain the observed symptom: `is finished` can become `is fin`.
- [ ] Explain why this is more likely on short final words/syllables near button release.

## Cause
- [ ] `requestStop()` sets `recording = false`.
- [ ] The recorder loop previously used `while (recording && r != null)`.
- [ ] That means the loop could stop before draining the last `AudioRecord` buffers.
- [ ] Final recognizer silence cannot recover speech that was never captured.

## Fix
- [ ] After stop request, drain 4 more recorder reads.
- [ ] Each read is about 50 ms at 16 kHz, so max added tail is about 200 ms.
- [ ] Real tail audio reaches streaming ASR before `inputFinished()`.
- [ ] Existing final silence still helps the recognizer commit the final hypothesis.

## Verification
- [ ] Speak `is finished`, release immediately after `finished`, confirm final ASR includes the full word.
- [ ] Repeat with `recording is finished`, `translation is finished`, and `the meeting is finished`.
- [ ] Check latency remains acceptable after release.
