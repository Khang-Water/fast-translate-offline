# ASR Module

## Scope

The ASR module lives under `app/src/main/java/com/example/translationapp/feature_asr/`.
It implements the shared contract from `engine/Engines.kt`:

```kotlin
interface AsrEngine {
    fun transcribe(pcm: ShortArray, sampleRate: Int, lang: Lang): AsrResult
}
```

ASR does not call Translation or TTS. The ASR demo screen is standalone and only shows transcript, rolling-window logs, metrics, and benchmark output.

## Runtime

Runtime target is Sherpa-ONNX Android streaming ASR through the local AAR loaded from `app/libs/*.aar`.

Use:

```powershell
bash scripts/setup-all-models.sh
```

Or run the ASR-only piece after libraries and MT are already installed:

```powershell
bash scripts/setup-libs.sh
bash scripts/setup-asr-models.sh
```

## Models

| Language | Status | Model | Source | Notes |
|---|---|---|---|---|
| VI | implemented target | streaming zipformer2, chunk 16 / left 128 | `models/asr_streaming/vi` | 0/300 blank transcripts in latest Android benchmark |
| EN | implemented target, quality risk | streaming zipformer2, chunk 16 / left 128 | `models/asr_streaming/en` | 46/300 blank transcripts in latest Android benchmark; needs local model A/B before production-quality EN |
| ZH | implemented target | streaming zipformer2, chunk 16 / left 128 | `models/asr_streaming/zh` | Chinese streaming ASR uses the upstream Sherpa mixed-precision command: int8 encoder/joiner with the standard decoder `.onnx` |

Korean is intentionally not wired into the app yet.

## Long Speech Strategy

This module uses `StreamingAsrSession`. Long hold-to-talk recordings are fed in 100 ms chunks and segmented by streaming endpoint events:

```text
chunkMs = 100
streamingEndpoint = true
segmentController = StreamingSegmentController
```

Every processed window logs:

```text
Metrics: ASR partial segment=N text=...
Metrics: ASR final segment=N reason=... text=...
```

The final transcript is shown after release/Stop.

## Audio File Input

The MVP accepts WAV only:

```text
PCM16
Mono
16 kHz
```

Other audio formats are rejected with a clear UI error.

## Benchmark CSV

Streaming benchmark output includes:

```text
language,audio_file,dataset,split,domain,audio_ms,wall_ms,inference_ms,rtf,ram_mb,partial_events,final_events,transcript,reference_text,wer,cer
```

Accuracy policy:

- If reference transcript is provided, compute WER/CER.
- If no reference exists, write `manual_review_required`.
- Do not create fake benchmark artifacts.

## Bundled Smoke Benchmark

The ASR Demo screen includes a `Smoke` button. It runs the selected language
through `StreamingAsrSession` against bundled real WAV assets:

| Selected language | Asset |
|---|---|
| VI | `models/asr_streaming/vi/test_wavs/0.wav` |
| EN | `models/asr_streaming/en/test_wavs/0.wav` |
| ZH | `models/asr_streaming/zh/test_wavs/DEV_T0000000000.wav` |

Expected result on device:

```text
Transcript is non-empty
Metrics show latency/RTF/audio duration
Streaming cache path is shown in the Metrics panel
Logcat contains streaming Metrics ASR lines
```

## Verification

Current local verification:

| Check | Evidence | Result |
|---|---|---|
| Unit tests | `.\gradlew.bat --no-daemon :app:testDebugUnitTest` with `TMP/TEMP=D:\tmp` | PASS |
| Debug APK build | `.\gradlew.bat --no-daemon :app:assembleDebug` with `TMP/TEMP=D:\tmp` | PASS |
| Debug APK artifact | `app/build/outputs/apk/debug/app-debug.apk` | PASS, 601681711 bytes with streaming ASR assets only |
| Full setup script | `bash scripts/setup-all-models.sh` | Installs sherpa AAR, TTS voices, MT models, and streaming ASR models |
| Model setup guard | `.\gradlew.bat :app:verifyRuntimeAssets` | Fails before build if local runtime assets are missing |
| ASR setup script | `bash scripts/setup-asr-models.sh` | Installs configured streaming VI/EN/ZH models |
| ASR boundary | `rg "StubAsrEngine|StubTranslator|StubTtsEngine|Translator|TtsEngine" feature_asr AsrDemoActivity.kt` | PASS, no results |
| AndroidTest compile | `.\gradlew.bat :app:compileDebugAndroidTestKotlin` | BLOCKED by PKIX SSL resolving existing `androidx.test` dependencies |
| Device availability | `adb devices -l` | PENDING, no device/emulator attached |

Device verification required before marking ASR complete:

```powershell
$env:TMP = "D:\tmp"
$env:TEMP = "D:\tmp"
$env:GRADLE_OPTS = "-Djava.io.tmpdir=D:\tmp"
.\gradlew.bat :app:installDebug
adb logcat -c
```

Manual device checks:

- Tap `Smoke` with VI and EN selected; confirm transcript, metrics, and CSV path.
- Mic hold-to-talk returns real transcript.
- WAV file returns real transcript.
- Streaming partial/final text appears for long recordings.
- Metrics appear in the ASR demo UI.
- Benchmark CSV is generated with real values.
- Airplane mode still works after models are installed.
