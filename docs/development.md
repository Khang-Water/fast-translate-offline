# Development

Fast Translate Offline is a native Android app for offline speech translation.

## Stack

| Area | Choice |
|---|---|
| Language | Kotlin |
| UI | Android views, AppCompat, Material |
| ML runtime | sherpa-onnx and ONNX Runtime Android |
| Build | Gradle / Android Gradle Plugin |
| minSdk | 26 |
| targetSdk | 36 |
| ABI | `arm64-v8a` |

## Pipeline

```text
mic -> ASR -> MT -> TTS -> speaker
```

Main runtime pieces:

- ASR: streaming sherpa-onnx recognizers.
- MT: OPUS-MT ONNX models through ONNX Runtime Android.
- TTS: Piper voices through sherpa-onnx.
- Orchestration: pipeline code under `app/src/main/java/com/example/translationapp/pipeline/`.

## First Setup

```bash
bash scripts/setup-all-models.sh
```

This downloads local runtime assets into ignored paths under `app/libs/` and
`app/src/main/assets/models/`.

## Build

```bash
./gradlew installDebug
```

`preBuild` depends on `:app:verifyRuntimeAssets`. Missing models fail fast with
the setup command instead of producing a broken APK.

## Useful Commands

```bash
./gradlew :app:verifyRuntimeAssets
./gradlew test
./gradlew installDebug
```

## Git Rules

Do not commit:

- downloaded models
- `.onnx`, `.bin`, `.gguf`, `.aar` runtime artifacts
- generated benchmark result folders

Document meaningful runtime changes in the small docs that remain here. Delete
session notes instead of adding more archive files.
