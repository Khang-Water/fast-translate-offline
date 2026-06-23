# ASR Text Normalization

ASR can return spoken-form text. Before MT, the app converts a small set of
safe spoken forms into written forms.

Code:

- `app/src/main/java/com/example/translationapp/pipeline/MtInputNormalizer.kt`
- `app/src/main/java/com/example/translationapp/pipeline/PipelineOrchestrator.kt`

Flow:

```text
ASR final segments -> context buffer -> normalized source text -> MT -> TTS/UI
```

## Covered Cases

| Class | Example |
|---|---|
| Time | `ba gio nam muoi lam` -> `3:55` |
| Date | `ngay muoi hai thang sau` -> `June 12` |
| Percent | `nam muoi phan tram` -> `50%` |
| Money | `hai muoi nghin dong` -> `20000 VND` |
| Phone-like digits | `khong chin mot hai ba bon nam sau bay` -> `091234567` |
| Safe counts | `hai muoi ba nguoi` -> `23 nguoi` |

## Policy

Rules are marker-driven. They require words like `gio`, `ngay`, `thang`,
`phan tram`, `dong`, `dollars`, `percent`, or a long digit sequence.

Do not globally replace every number word. That changes meaning in normal
sentences.

## Not Covered

- emails
- URLs
- addresses
- acronyms
- product codes
- arbitrary punctuation
- decimal/fraction handling

Add new classes only with tests.

## Tests

```bash
./gradlew :app:testDebugUnitTest
```
