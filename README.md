# Fast Translate Offline

Android offline live interpreter for English, Vietnamese, and Chinese speech.
After model setup, runtime inference stays on device: microphone audio is
transcribed, translated, synthesized, and played back locally.

```text
mic -> streaming ASR -> MT (OPUS-MT/ONNX) -> TTS (Piper/sherpa-onnx) -> speaker
```

## Features

- Live Session: tap once for continuous interpreting.
- Push-To-Talk: hold for one captured turn; translated audio plays after release.
- Supported directions:
  - English <-> Vietnamese
  - Vietnamese <-> Chinese through an English pivot
- Shared ASR, MT, and TTS stack across both modes.
- Direction hotswap when reverse-pair models are already loaded.
- WebRTC acoustic echo cancellation plus playback gating to avoid self-trigger loops.
- Low-memory ONNX Runtime session options and inactive model release for long sessions.

## Models

Required runtime assets are downloaded locally and are not committed to git.

| Stage | Runtime | Models |
|---|---|---|
| ASR | sherpa-onnx | EN Zipformer, VI Zipformer RNNT, ZH Zipformer2 |
| MT | ONNX Runtime Android | OPUS-MT EN<->VI, EN<->ZH |
| TTS | sherpa-onnx / Piper | EN Amy, VI vais1000, ZH huayan x_low |

## Setup

Run once after cloning, or after pulling model/script changes:

```bash
bash scripts/setup-all-models.sh
```

Manual setup pieces:

```bash
bash scripts/setup-libs.sh        # sherpa-onnx AAR, TTS voices, ONNX runtime patch
bash scripts/setup-models.sh      # MT models
bash scripts/setup-asr-models.sh  # streaming ASR models
```

Optional Vietnamese semantic turn detection:

```bash
bash scripts/setup-turn-detector.sh
```

## Build And Install

Use JDK 17. Android Studio's bundled JBR works.

```bash
./gradlew installDebug
```

Gradle runs `:app:verifyRuntimeAssets` before Android builds. If model files are
missing, the build fails early and prints the setup command instead of producing
an APK that crashes at runtime.

## Development

- Android package: `com.example.translationapp`
- minSdk: 26
- targetSdk: 36
- primary ABI: `arm64-v8a`
- UI: classic Android views with AppCompat/Material

Useful commands:

```bash
./gradlew :app:verifyRuntimeAssets
./gradlew test
./gradlew installDebug
```

## Key Docs

- [Docs index](docs/index.md)
- [Development](docs/development.md)
- [ASR](docs/asr.md)
- [ASR text normalization](docs/asr-text-normalization.md)
- [MT benchmark](docs/mt-benchmark.md)
- [TTS benchmark](docs/tts-benchmark.md)
- [Engineering challenges](docs/engineering-challenges.md)
- [Authors](AUTHORS.md)

## Implementation Notes

- sherpa-onnx and onnxruntime-android both ship `libonnxruntime.so`.
  `scripts/setup-libs.sh` patches sherpa's copy to `libort_sherpa.so` so ASR/TTS
  and MT can coexist in one APK. See [Engineering challenges](docs/engineering-challenges.md).
- ASR text normalization runs before MT for common Vietnamese and English spoken
  forms such as times, dates, percentages, money, phone numbers, and safe counts.
  See [ASR text normalization](docs/asr-text-normalization.md).
