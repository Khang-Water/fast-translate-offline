# Manual MT Quality Start Report

Date: 2026-06-15

## Scope
- Direction: EN->VI
- Base model: `Helsinki-NLP/opus-mt-en-vi`
- Fine-tuned model: `datnth1709/finetuned_HelsinkiNLP-opus-mt-en-vi_PhoMT`
- Script: `scripts/manual_compare_mt_en_vi.py`
- Raw outputs: `benchmark/results/manual_mt_en_vi_quality.jsonl`

## Preprocessing Path
- App pipeline does preprocess ASR text before MT: `PipelineOrchestrator` calls `MtInputNormalizer.normalizeForMt(...)`.
- For EN input, the normalizer rewrites selected spoken numbers/times/dates/currencies and then truecases the first alphabetic character.
- `OnnxTranslator` also trims/NFC-normalizes input and lowercases all-uppercase input, but it does not fix all-lowercase ASR by itself.
- This report now tests three variants per case:
  - `original`: normal written text.
  - `asr_lower`: lowercase/no final punctuation, approximating EN ASR output.
  - `app_like_preprocess`: small Python mirror for these cases, approximating EN app preprocessing.

## Initial Judgment
PhoMT-finetuned model is better for app use in this manual pass, especially on lowercase ASR-like input.

| Case | Winner | Reason |
|---|---|---|
| Greeting | Tie | Both output natural Vietnamese. |
| ASR-like booking command | PhoMT | Base repeats words and mangles time; PhoMT preserves booking intent and `7:30`. |
| App command | Tie/slight base | Both correct; base says `Vui lòng`, PhoMT says `Xin hãy`. |
| Travel sentence | PhoMT | Better Vietnamese fluency and correct `Đà Nẵng` accents. |
| Medical/news entity | PhoMT | Preserves `Patient 247`; base changes it to `277` and drops `Binh`. |
| Legal/news sentence | PhoMT | Better formal/news register; base drops `all legal entities`. |
| Tech sentence | PhoMT | Better `ứng dụng`, `nhận dạng giọng nói`, `dịch máy`; both are imperfect for TTS phrase. |
| Negation/instruction | PhoMT | Preserves microphone; base mistranslates microphone as phone. |

## Failure Notes
- Base OPUS has severe robustness issues on lowercase ASR-like input.
- Base OPUS can corrupt numbers, which is high-risk for interpreter use.
- PhoMT is better overall but still imperfect on technical phrase `text to speech`.
- Current Android `en_vi` export already points to PhoMT-finetuned model per `scripts/export-mt-onnx.py`.

## Lowercase ASR Findings
- Greeting is robust for both models.
- Lowercase app command hurts both models because `vietnamese` becomes an ordinary lowercase token; base degrades badly, PhoMT outputs `vitnamese`.
- Lowercase named entities hurt base much more: `Patient 247` becomes `Bệnh nhân 277... ho ho ho...`; PhoMT preserves `247`.
- App-like preprocessing helps time normalization (`seven thirty` -> `7:30`) but does not rescue base OPUS.
- PhoMT remains stronger after app-like preprocessing on travel, medical, legal, tech, and instruction cases.

## Benchmark Runtime Caveat
- `docs/mt_benchmark_report.md` is quantized ONNX on-device, dataset `PhoMT_validation.csv`, 500 samples per direction.
- `docs/MT-benchmark.md` and `docs/combined_beam5_bleu_latency_table.md` are CTranslate2 (`ct2`, `ct2_pipeline`) int8 beam-5 comparison tables, not Android ONNX.
- `scripts/manual_compare_mt_en_vi.py` uses local Hugging Face PyTorch models for manual quality probing, not ONNX/int8. Use Android ONNX or exported ONNX parity test before final runtime-quality claims.

## ONNX Int8 Parity Probe
- Script: `scripts/onnx_parity_mt_en_vi.py`
- Raw outputs: `benchmark/results/onnx_parity_mt_en_vi.jsonl`
- Scope: current app `en_vi` asset only, which is PhoMT-finetuned OPUS exported to int8 ONNX.
- Comparison: app ONNX greedy vs HF PhoMT greedy on the same 27 input variants.
- Exact match: 16/27 rows.

Important parity findings:
- Good: greetings, app command, legal lower, tech app-like, and microphone lower/app-like are exact or semantically close.
- Good: `Tomorrow.`, `tomorrow`, and app-like `Tomorrow` all produce `Ngày mai` / `Ngày mai.` in the current desktop ONNX parity test.
- Good: app-like time normalization helps ONNX output: `I want to book a table for two at 7:30` -> `Tôi muốn đặt bàn cho hai người lúc 7 giờ 30.`
- Risk: int8 ONNX can lose Vietnamese name/location accents or distort entities:
  - `Da Nang` -> ONNX `Đà Nam`, HF `Đà Nẵng`.
  - `Binh Thanh` -> ONNX `Binh Thanh` or `binh chủng`, HF `Bình Thanh` / `binh thanh`.
  - lowercase `ho chi minh` -> ONNX `ho chimig`.
- Interpretation: PhoMT model choice still looks right, but final app quality must be judged on ONNX/int8 outputs, not only HF PyTorch outputs.
- If Android app outputs `- Chào.` for `Tomorrow.`, current repo assets do not reproduce it on desktop ONNX. Most likely branch is stale copied model/tokenizer files under app `filesDir`, because Android copies assets out of APK before ONNX Runtime opens them. `OnnxTranslator.ensureOnDisk()` now fingerprints assets with `size:sha256`, so the next rebuilt app run recopies assets even when a re-export has the same byte size.

## Next Manual Cases
- Add 20 short spoken commands from real app usage.
- Add 10 ASR-lowercase/no-punctuation sentences.
- Add 10 numbers/dates/times cases.
- Add 10 medical/news-style cases from PhoMT-like domain.
- Compare HF output with Android ONNX output to catch export/runtime bugs.

## Teaching Checkpoint
Before expanding test set, human should explain:
- Why base OPUS failed badly on the lowercase booking sentence.
- Why number preservation matters more than small fluency differences.
- Why PhoMT BLEU advantage does not fully replace manual app-domain checks.
