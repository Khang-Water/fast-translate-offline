# Codebase Evolution Teaching Checklist

Purpose: track understanding for the `docs/codebase-architecture-evolution.md`
update. The doc was expanded from a high-level architecture note into a dated
commit-history explanation of how the app became an offline live interpreter.
This checklist now also covers the latest all-refs commits: `5c499f3` on
`origin/multi-opus-copy`, `3399e0e` on current `multi-opus`, and `9ce16de` on
`main`. The key teaching point is the distinction between a parallel
compact-controls branch, current resident-flow hotswap architecture, and a
mainline merge that changes branch availability without adding a new runtime
feature.
It also tracks the current working-tree UI split where Live Session and
Push-To-Talk are separate buttons sharing the same model pipeline.

Legend:

- `[x]` means covered in the document or during the session.
- `[ ]` means the human still needs to restate, quiz, or debug it back.

## Problem Understanding

- [x] Explain the original documentation gap: the project evolution section was
  too product-level and did not show timestamps, weekly achievements, branch
  context, or why architecture changed over time.
- [x] Explain why "check all commits" does not mean every commit should become a
  diagram node: merge-only, cleanup, generated-folder deletion, and duplicate
  branch commits are better represented in audit summaries.
- [x] Explain the main development branches/workstreams:
  foundation/setup, TTS, ASR, MT, VI/ZH, semantic turns, UI/observability, echo
  hardening.
- [ ] Human can restate why the app evolution is not a straight-line story.
- [x] Explain the latest documentation gap: the previous audit stopped at
  `a0b8112`, so it missed the June 18 all-refs commits.
- [x] Explain the branch nuance: `5c499f3` is on `origin/multi-opus-copy`, not an
  ancestor of current `multi-opus` tip `3399e0e`.
- [x] Explain the mainline nuance: `9ce16de` merges `multi-opus` into `main`, so
  it matters for branch state even though it does not add a new runtime design.
- [ ] Human can restate why a live direction swap is more dangerous than a normal
  stopped-session direction change.
- [x] Explain the current working-tree UI gap: docs that said "tap mic" missed
  that `btnMic` is now Live Session while `btnPtt` is Push-To-Talk.
- [ ] Human can restate why a working-tree architecture note is different from a
  committed timeline milestone.

## Solution Understanding

- [x] Explain the solution structure:
  audit scope, current architecture, activity diagram, weekly achievements, dated
  milestone table, branch/workstream table, feature inventory, evidence summary,
  design tradeoffs, broader impact, risks.
- [x] Explain why the Project Evolution Activity Diagram is weekly/product-level
  while the milestone table carries exact commit timestamps.
- [x] Explain why the doc now explicitly distinguishes current Sherpa/Zipformer
  ASR from historical Whisper references.
- [x] Explain why benchmark docs, setup scripts, and debug console are considered
  architecture evidence, not just side artifacts.
- [ ] Human can explain why timestamped milestones are useful for architecture
  review and stakeholder presentation.
- [ ] Human can explain one edge case from the doc:
  stale async results, speaker echo loop, missing model assets, or VI/ZH pivot
  quality compounding.
- [x] Explain the hotswap solution: keep the reverse flow resident, verify it
  with `isFlowResident()`, increment `activeCaptureGeneration`, discard the old
  ASR session and buffered TTS, then create a fresh `ActiveInterpreterCapture`.
- [x] Explain why `AsrQualityMode.Fast` is the default: avoiding offline final
  recognizer loads keeps live-session memory lower.
- [x] Explain why `OrtSessionOptionsFactory.lowMemory()` matters: Java-side ONNX
  sessions should not pin high-water native arenas after long decoder turns.
- [ ] Human can explain why hotswap clears live ASR partials but keeps translated
  history.
- [x] Explain the two-button solution: `CaptureMode.LIVE` toggles the continuous
  interpreter, while `CaptureMode.PTT` captures during hold and releases buffered
  TTS on button-up.
- [ ] Human can explain why both buttons can share ASR/MT/TTS but still need
  separate UI/playback state.

## Broader Context

- [x] Explain why this matters: the app shifted from isolated demos into a live
  interpreter where race conditions, memory pressure, model setup, and audio echo
  dominate reliability.
- [x] Explain how changes impact product and engineering:
  offline runtime, larger assets, setup verification, observable debug timeline,
  model-boundary quality risks.
- [ ] Human can connect weekly achievements to product maturity:
  Week 1 skeleton, Week 2 measured/observable multi-language behavior, Week 3
  live-session hardening, Week 4 parallel controls branch plus current resident
  hotswap and mainline merge.
- [ ] Human can connect memory policy to product behavior: instant swaps require
  warm resident models, so memory trimming and low-memory ORT options are not
  optional implementation details.
- [ ] Human can explain why `git log --all` can contain important history that is
  not current runtime behavior.
- [ ] Human can explain why a merge commit can be architecturally important even
  when it adds no new feature code.

## Verification Log

- [ ] Human restated the documentation problem in her own words.
- [ ] Human explained why the diagram is grouped by week instead of listing all
  119 all-refs commits.
- [ ] Human answered one quiz question about branch/workstream evolution.
- [ ] Human explained one design tradeoff from the updated doc.
- [ ] Human explained why generation guards are required after a live hotswap.
- [ ] Human explained one memory edge case: offline final recognizer residency,
  ONNX arena ratcheting, or turn-detector release.
- [ ] Human explained the difference between `origin/multi-opus-copy` evidence and
  current `multi-opus` implementation.
- [ ] Human explained what changed when `main` merged `multi-opus`.
- [ ] Human explained the Live Session versus Push-To-Talk button contract.

## Quiz Bank

1. Open-ended: Why is `DebugBus` part of the architecture story instead of only a
   developer convenience?
2. Multiple choice: Which table is responsible for exact timestamps?
   - A. Weekly Achievements
   - B. Dated Milestone Timeline
   - C. Easy Mental Model
3. Open-ended: Why can VI/ZH pivot translation fail even if each individual model
   runs locally and quickly?
4. Multiple choice: Why does the activity diagram group commits by week?
   - A. To hide missing commits
   - B. To make product evolution readable while audit tables keep details
   - C. Because Mermaid cannot render more than ten nodes
5. Open-ended: During live hotswap, why is it not enough to just change the
   `flow` variable?
6. Multiple choice: What must be true before a live direction hotswap is allowed?
   - A. The reverse flow is already resident and warmed.
   - B. The old ASR partial has at least three words.
   - C. The debug screen is open.
7. Open-ended: Why does disabling ORT CPU arenas help a 4GB device survive long
   conversation sessions?
8. Multiple choice: Why does `Fast` ASR mode avoid offline final recognizers by
   default?
   - A. Offline recognizers are never useful.
   - B. It lowers memory and latency risk for live sessions.
   - C. It prevents semantic VAD from running.
9. Open-ended: Why should `9ce16de` be documented even though it is "just" a
   merge commit?
10. Open-ended: Why is it wrong to describe the current UI as one "mic button"?
