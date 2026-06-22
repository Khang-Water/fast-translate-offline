# CAPU Model Teaching Checklist

## What Human Should Understand

- [ ] Problem: `dragonSwing/vibert-capu` model card claims it can restore punctuation plus complex casing like `MobiFone` and `YouTube`, but current app output does not show those forms.
- [x] Cause branch 1: app had no bundled CAPU assets at `app/src/main/assets/models/punctuation/vi`, so `VibertCapuRestorer.ensureLoaded()` failed and degraded to lowercase passthrough. Local install now adds `vocab.txt`, `labels.txt`, and `vibert-capu.int8.onnx`.
- [x] Cause branch 2: even if an ONNX model was added, Kotlin decoder only handled simple labels: `$TRANSFORM_CASE_CAPITAL`, `$TRANSFORM_CASE_UPPER`, `$TRANSFORM_CASE_LOWER`, and `$APPEND_*` punctuation. Other GECToR labels were treated as `$KEEP`.
- [ ] Why branch 2 matters: complex brand casing (`mobifone` -> `MobiFone`, `youtube` -> `YouTube`) usually needs label vocabulary transforms beyond simple first-letter capitalization. If those labels are ignored, app cannot reproduce model-card examples.
- [ ] Integration difference: Hugging Face usage loads `GecBERTModel` from repo code and vocabulary, not a plain token-classification pipeline alone. That postprocessor applies edit labels. Current Android code is a partial custom decoder.
- [ ] UI path: VI ASR display/MT path calls `capuRestorer.restoreCaseOnly(text)`, so punctuation labels are intentionally ignored there.
- [ ] Turn-detector path: `NamoTurnDetector` calls `restorer.restore(text)`, so punctuation is allowed there, but only if CAPU assets load.
- [ ] Broader impact: missing or partial CAPU affects VI display casing, MT input quality, and semantic turn detector text quality.

## Fix Options

- [x] Minimal enablement: export and bundle `vocabulary`, `labels.txt`, and `vibert-capu.int8.onnx` under `app/src/main/assets/models/punctuation/vi`.
- [x] Correctness fix: port the original `GecBERTModel` edit application logic for `$TRANSFORM_CASE_CAPITAL_1` and `$TRANSFORM_CASE_UPPER_-1` to Android, instead of treating those labels as `$KEEP`.
- [ ] Safety fix: add tests for `mobifone -> MobiFone`, `youtube -> YouTube`, `5 g -> 5G`, sentence initial capitalization, and punctuation placement.
- [ ] Product decision: decide whether MT input should remain case-only or use punctuation too. Case-only avoids punctuation side effects, but loses sentence-boundary hints for MT.

## Check Questions

- [ ] Explain why missing assets make the restorer return lowercase text instead of crashing.
- [ ] Explain why adding only `vibert-capu.int8.onnx` is not enough.
- [ ] Explain why `$TRANSFORM_CASE_CAPITAL` can make `Mobifone` but not `MobiFone`.
- [ ] Explain why Hugging Face model-card examples may work in Python but not current Android code.
- [ ] Explain which app paths are impacted: display, MT, turn detector.
