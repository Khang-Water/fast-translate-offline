# MT input normalization report

Date: 2026-06-08

## Goal

The app receives spoken-form ASR output, buffers final ASR segments, then sends the text to MT. The normalizer now performs conservative inverse text normalization after the MT context buffer has produced a stable text span and before `Translator.translate(...)`. The same normalized source text is shown in the transcript UI, so the user sees the text that MT consumed.

## Research basis

Inverse text normalization (ITN) converts spoken ASR output into written-domain text for readability and downstream processing. NVIDIA's NeMo ITN work describes this as a spoken-domain ASR output to written-domain conversion problem and notes that production systems often use hand-written WFST grammars because unrecoverable errors are costly: https://arxiv.org/abs/2104.05055 and https://research.nvidia.com/publication/2021-04_nemo-inverse-text-normalization-development-production

NeMo's text normalization documentation describes common "semiotic" spans such as numbers, times, dates, and monetary amounts, and also warns that URLs, email addresses, abbreviations, and similar classes can create high-risk unrecoverable errors if handled too broadly: https://docs.nvidia.com/nemo-framework/user-guide/25.02/nemotoolkit/nlp/text_normalization/nn_text_normalization.html

For Vietnamese specifically, the VietNormalizer paper identifies real-world Vietnamese non-standard words including numbers, dates, times, currency amounts, percentages, acronyms, and foreign-language terms. It also supports the practical choice of a rule-based pipeline for low-overhead normalization: https://arxiv.org/abs/2603.04145

## Implemented scope

The implementation intentionally covers a small, high-confidence subset:

| Class | Vietnamese examples | English examples |
| --- | --- | --- |
| Time | `ba gio nam muoi lam` -> `3:55`; `ba gio muoi phut` -> `3:10`; `ba gio 10 phut` -> `3:10`; `MUOI GIO HAI MUOI` -> `10:20`; `muoi gio ruoi` -> `10:30`; `muoi mot gio kem muoi lam` -> `10:45` | `at ten twenty` -> `at 10:20` |
| Date | `ngay muoi hai thang sau` -> `June 12`; `ngay muoi hai thang sau nam hai nghin khong tram hai muoi sau` -> `June 12, 2026` | `june fifth twenty twenty six` -> `June 5, 2026` |
| Percentage | `nam muoi phan tram` -> `50%` | `fifty percent` -> `50%` |
| Currency | `hai muoi nghin dong` -> `20000 VND`; `nam do la` -> `$5` | `twenty dollars` -> `$20` |
| Phone-like digit sequence | `khong chin mot hai ba bon nam sau bay` -> `091234567` | `zero nine one two three four five six seven` -> `091234567` |
| Safe cardinals before common units/nouns | `hai muoi ba nguoi`; `muoi hai lan` -> `23 nguoi`; `12 lan` | `twenty three people` -> `23 people` |

## Why this subset

The normalizer is deliberately marker-driven. It looks for explicit context words such as `gio`, `ngay`, `thang`, `phan tram`, `dong`, `dollars`, `percent`, month names, or long digit-only sequences. This avoids broad replacement of every number word, which could change meaning in normal sentences.

The code avoids email, URL, acronyms, product codes, addresses, and arbitrary punctuation normalization. Those classes need stronger grammars because the same spoken words can mean literal text, identifiers, names, or quantities depending on context.

## Runtime location

The normalizer is implemented in:

`app/src/main/java/com/example/translationapp/pipeline/MtInputNormalizer.kt`

It is called from:

`app/src/main/java/com/example/translationapp/pipeline/PipelineOrchestrator.kt`

Data flow:

`ASR final segments -> MtContextBuffer -> normalized source text -> MT -> TTS/UI`

## Tests

Coverage is in:

`app/src/test/java/com/example/translationapp/pipeline/MtInputNormalizerTest.kt`

`app/src/test/java/com/example/translationapp/pipeline/PipelineOrchestratorTest.kt`

The tests verify Vietnamese and English normalization classes, uppercase Vietnamese input, tone-marked Vietnamese input, and that the UI/MT source text both use the normalized source.

## Known limitations

- Vietnamese `bay gio` is ambiguous between `bay gio` without marks and `bay gio` as "now"; hour-only `bay gio` is not aggressively normalized unless minutes or stronger context are present.
- Date output uses English month names for Vietnamese and English inputs (`June 12`, `June 12, 2026`, `June 5, 2026`) so downstream MT/TTS does not speak slash-separated dates.
- Decimal numbers, fractions, addresses, emails, URLs, acronyms, model names, and product codes are not normalized yet.
- Currency supports only simple VND/USD-style spoken forms.
- The parser is rule-based and fast, but should grow only with tests for each new class.

## Extension guidance

Add one class at a time. For each new rule:

1. Add failing tests with realistic ASR text.
2. Require an explicit marker or narrow context.
3. Avoid replacing ambiguous words globally.
4. Keep the original ASR text available in logs if deeper debugging is needed.
5. Run `:app:testDebugUnitTest` and install on emulator before handing off.
