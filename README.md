# TranslationApp

On-device Android live interpreter for EN<->VI and VI<->ZH conversation, with
VI<->ZH translation routed through an English-pivot MT path and on-device Chinese
TTS (Piper huayan x_low voice). Runtime inference is local after setup; the app
must not require internet on device.

**Pipeline:** Mic -> streaming ASR -> MT (OPUS-MT/ONNX) -> TTS (Piper/sherpa-onnx) -> speaker

Current mainline architecture includes:

- Two front-page controls:
  - Live Session button: tap to start/stop continuous interpreting.
  - Push-To-Talk button: press and hold for one captured turn; translated audio
    is buffered and released when the button is lifted.
- Shared ASR -> MT -> TTS model stack across Live Session and Push-To-Talk.
- Direction hotswap when the reverse language pair is already resident.
- WebRTC AEC plus conservative speaker playback/tail gating to prevent self-trigger loops.
- Low-memory ONNX Runtime session options and inactive model release for long sessions.

## ASR Models

- **English (EN)**: `sherpa-onnx-streaming-zipformer-en-2023-06-26`
  - Streaming Zipformer architecture (int8 quantized)
  - Source: csukuangfj on Hugging Face
  
- **Vietnamese (VI)**: `Zipformer-30M-RNNT-Streaming-6000h`
  - 30M parameter streaming Zipformer with RNNT (Recurrent Neural Network Transducer)
  - Trained on 6000 hours of Vietnamese audio
  - Source: hynt on Hugging Face

- **Chinese (ZH)**: `sherpa-onnx-streaming-zipformer-multi-zh-hans-2023-12-12`
  - Streaming Zipformer2 ASR with int8 encoder/decoder/joiner
  - Source: k2-fsa on Hugging Face

All three models run locally on-device using sherpa-onnx inference engine for ultra-low latency streaming ASR.

## Setup

Run this once after cloning or pulling model changes:

```bash
bash scripts/setup-all-models.sh
```

You can also run the pieces manually:

```bash
bash scripts/setup-libs.sh        # sherpa-onnx AAR + EN/VI/ZH TTS voices + ELF patch
bash scripts/setup-models.sh      # MT models (OPUS-MT EN↔VI)
bash scripts/setup-asr-models.sh  # streaming ASR models (EN/VI/ZH)
```

## Build

```bash
./gradlew installDebug   # requires JAVA_HOME=<Android Studio>/jbr
```

Gradle runs `:app:verifyRuntimeAssets` before build. If a fresh checkout is missing local model files, the build fails early and prints the setup command instead of producing an APK that crashes at runtime.

## Chuẩn hóa văn bản ASR (ASR Text Normalization)

Ứng dụng thực hiện chuẩn hóa văn bản ngược (Inverse Text Normalization - ITN) trên kết quả ASR thô trước khi gửi đến công cụ dịch máy (MT). Logic này được xử lý bởi file [MtInputNormalizer.kt](file:///d:/AI_thucchien/VSF/fast-translation/app/src/main/java/com/example/translationapp/pipeline/MtInputNormalizer.kt) cho tiếng Việt và tiếng Anh:

- **Thời gian**: "ba giờ mười lăm" $\rightarrow$ `3:15`, "ba giờ rưỡi" $\rightarrow$ `3:30`, "bốn giờ kém mười lăm" $\rightarrow$ `3:45`.
- **Ngày tháng**: "ngày mười hai tháng sáu năm hai nghìn không trăm hai mươi sáu" $\rightarrow$ `12/6/2026`.
- **Phần trăm**: "năm mươi phần trăm" $\rightarrow$ `50%`.
- **Tiền tệ**: "hai mươi nghìn đồng" $\rightarrow$ `20000 VND`, "hai mươi đô la" $\rightarrow$ `$20`.
- **Số điện thoại/Chuỗi số**: Chuỗi số liên tiếp $\ge$ 7 chữ số $\rightarrow$ `091234567`.
- **Số đếm an toàn**: Số đếm đứng trước danh từ đơn vị phổ biến (ví dụ: "người", "lần") $\rightarrow$ `23 người`.

Chi tiết thiết kế và hướng dẫn mở rộng xem tại [docs/mt_input_normalization_report.md](file:///d:/AI_thucchien/VSF/fast-translation/docs/mt_input_normalization_report.md).

## Notes

- **Dual ONNX conflict:** sherpa-onnx and onnxruntime-android both ship `libonnxruntime.so`. `setup-libs.sh` patches sherpa's copy to `libort_sherpa.so` to prevent crashes. See [docs/CHALLENGES.md](file:///d:/AI_thucchien/VSF/fast-translation/docs/CHALLENGES.md).
- minSdk 26 (Android 8.0), targetSdk 36

## Authors

| Module | Author |
|--------|--------|
| ASR | trannhatvi-ai |
| MT | abcdefya |
| TTS + UI | Khang-Water |
