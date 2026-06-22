# MT Manual Quality Teaching Checklist

## Goal
- [ ] Explain why compare base OPUS EN->VI vs PhoMT-finetuned OPUS EN->VI.
- [ ] Explain which model is currently exported into Android assets.
- [ ] Explain why manual examples complement BLEU/latency benchmarks.
- [ ] Explain what makes a Vietnamese translation good: adequacy, fluency, terminology, numbers, names, punctuation.
- [ ] Explain edge cases: ASR-like lowercase text, greetings, long/news sentences, names/locations, dates/numbers, UI/command phrases.
- [ ] Explain possible outcomes: base better on generic text, finetune better on PhoMT/news domain, both fail on noisy ASR text.

## Problem Understanding
- [ ] Problem: automatic BLEU says one model wins, but app quality depends on real user utterances.
- [ ] Root cause: base OPUS and PhoMT-finetuned model optimize for different data distributions.
- [ ] Branch A: base OPUS may generalize better on conversational/simple sentences.
- [ ] Branch B: PhoMT finetune may preserve Vietnamese news/domain phrasing better.
- [ ] Branch C: tokenizer/export/runtime bugs can look like model quality bugs.

## Solution Understanding
- [ ] Use identical English inputs for both models.
- [ ] Keep decoding settings comparable.
- [ ] Score manually with short notes, not only numeric metrics.
- [ ] Separate model quality from Android ONNX runtime issues.
- [ ] Record evidence in a table for later app model decision.

## Broader Impact
- [ ] Model choice affects Android asset size, latency, accuracy, and user trust.
- [ ] EN->VI quality is central because pivot translation uses English as bridge.
- [ ] Manual findings should drive follow-up tests or export changes.

## Learner Verification
- [ ] Human can restate problem in her own words.
- [ ] Human can predict which examples should favor PhoMT.
- [ ] Human can explain one failure case and likely cause.
- [ ] Human can choose next test cases for app-relevant usage.
