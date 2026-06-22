# Fast Translation — Tài liệu phát triển (Development Guide)

> **Current-state note updated 2026-06-18:** this guide captures an early
> push-to-talk milestone. Current `main` now has a two-button interpreter UI:
> Live Session for continuous interpreting and Push-To-Talk for one held capture.
> It also has streaming ASR, semantic turn detection, AEC/playback gating, live
> direction hotswap, and low-memory ONNX session policy. Treat old "chưa cần
> VAD/streaming" lines below as historical planning context.

App Android dịch giọng nói **EN ↔ VI on-device** (offline). Hướng tới dự thi
[OneVoice AI Challenge](https://saigonaihub.com/OneVoiceAIChallenge) (finale 11/2026).

> **Mục tiêu tuần này:** demo **full luồng** `mic → ASR → MT → TTS` trên 1 app Android,
> chế độ **push-to-talk** (bấm-giữ-nói), **chưa cần VAD/streaming**. Mọi thứ chạy offline.

---

## 1. Kiến trúc & luồng dữ liệu

```
[Bấm-giữ nút] ─▶ ghi audio (16kHz mono PCM) ─▶ streaming ASR (Zipformer/Transducer ONNX) ─▶ MT (OPUS-MT ONNX) ─▶ TTS (Piper ONNX) ─▶ loa
                  (push-to-talk, KHÔNG VAD)        transcript           bản dịch              phát audio
```

**Runtime thống nhất:**
- [`sherpa-onnx`](https://github.com/k2-fsa/sherpa-onnx) (MIT) — gói sẵn **streaming ASR** + **Piper/VITS TTS**,
  có sẵn binding & app mẫu Android (Kotlin/JNI), chạy 100% offline.
- **Machine Translation (MT)** là phần sherpa-onnx KHÔNG làm → chạy riêng **OPUS-MT en↔vi** export sang ONNX,
  inference bằng **ONNX Runtime Android**.
- ❌ **Không dùng CTranslate2** (không hỗ trợ Android tốt). ❌ **Chưa dùng VAD** (push-to-talk thay thế ở demo này).

Tham khảo app mẫu offline-TTS Android: **VoxSherpa** (sherpa-onnx + Piper).

---

## 2. Môi trường thống nhất (BẮT BUỘC — mọi người dùng chung, không tự đổi)

| Thành phần | Phiên bản |
|---|---|
| Android Gradle Plugin | **9.2.1** |
| Gradle | **9.4.1** |
| Ngôn ngữ | **Kotlin** + JDK **17** |
| `compileSdk` / `targetSdk` | **36** (Android 16) |
| **`minSdk`** | **26** (Android 8.0) — mở AAudio low-latency, phủ ~96–97% máy |
| UI | **View-based + Material** (AppCompat), **không Compose** |
| Android Studio | Bản hỗ trợ AGP 9.2 (Narwhal trở lên) |
| Thiết bị test | **Máy thật** (bật USB debugging) — không chỉ emulator |

### Dependency runtime ML (thêm vào `app/build.gradle.kts`)
- `sherpa-onnx` Android — qua AAR/Maven của k2-fsa (xem release mới nhất, **KHÔNG tự build từ source**).
- `onnxruntime-android` — cho module MT.
- Coroutines (`kotlinx-coroutines-android`) — chạy pipeline off main-thread.

### Quản lý model (KHÔNG commit vào git)
- Để tất cả model ở `app/src/main/assets/models/{asr,mt,tts}/`.
- `.gitignore` đã chặn `app/src/main/assets/models/`, `*.onnx`, `*.bin`, `*.gguf`.
- Mỗi người ghi **link tải + checksum** model của mình vào mục của mình bên dưới.

### Lần đầu clone — tải AAR về (bắt buộc trước khi build)
```bash
bash scripts/setup-libs.sh      # tải sherpa-onnx-1.13.2.aar → app/libs/ (~55 MB)
```

### TTS tiếng Việt
`scripts/setup-libs.sh` tải voice public `vi_VN-vais1000-medium` cho tiếng Việt.
Không cần key nội bộ hay SDK chuẩn hóa riêng.

### Build & chạy
```bash
./gradlew assembleDebug          # build APK debug
./gradlew installDebug           # cài lên máy đang cắm
# hoặc mở bằng Android Studio rồi Run ▶ vào máy thật
```

---

## 3. Interface contract (NGUỒN SỰ THẬT để ghép module)

Package: `com.example.translationapp.engine`. 3 người code **sau** các interface này để ghép không vỡ.
Mỗi kết quả trả kèm `latencyMs` để log metrics.

```kotlin
package com.example.translationapp.engine

enum class Lang { EN, VI }

data class AsrResult(val text: String, val lang: Lang, val latencyMs: Long)
data class MtResult(val text: String, val latencyMs: Long)
data class TtsResult(val pcm: FloatArray, val sampleRate: Int, val latencyMs: Long)

/** ASR: PCM 16-bit mono → text. */
interface AsrEngine {
    fun transcribe(pcm: ShortArray, sampleRate: Int, lang: Lang): AsrResult
}

/** MT: dịch văn bản giữa 2 ngôn ngữ. */
interface Translator {
    fun translate(text: String, src: Lang, tgt: Lang): MtResult
}

/** TTS: text → PCM float để phát qua AudioTrack. */
interface TtsEngine {
    fun synthesize(text: String, lang: Lang): TtsResult
}
```

> Người TTS sẽ tạo **stub** cho `AsrEngine` và `Translator` (trả text giả) để app shell chạy được
> trước khi 2 module thật xong → 3 người làm song song không chặn nhau.

---

## 4. Phân công & step chi tiết

### 👤 Người TTS — kiêm App shell + Orchestration *(owner luồng)*
1. Thêm dependency sherpa-onnx vào `app/build.gradle.kts`.
2. **App shell**: 1 Activity — nút **push-to-talk** (`RecordButton`, giữ để nói), `RecyclerView` hiển thị
   transcript **song ngữ**, toggle chiều dịch **EN→VI / VI→EN**, xin quyền `RECORD_AUDIO`.
3. `AudioRecorder`: dùng `AudioRecord` ghi **PCM 16kHz mono** khi giữ nút → trả `ShortArray`.
4. Implement `TtsEngine` bằng sherpa-onnx `OfflineTts` (Piper voice), phát qua `AudioTrack`/AAudio.
5. `PipelineOrchestrator`: ghép `Asr → Translator → Tts` trên Coroutine (off main-thread),
   log latency từng stage + E2E.
6. Định nghĩa 3 interface (mục 3) + **stub** ASR/MT để app chạy độc lập.

**Model TTS** (ghi link tải khi chốt voice):
- Piper EN: `…`  • Piper/VITS VI: `…`  *(kiểm tra sherpa-onnx model zoo có `vi_VN` chất lượng không)*

### 👤 Người ASR
1. Implement streaming ASR bằng sherpa-onnx **OnlineRecognizer** qua `StreamingAsrSession`.
2. Tải **streaming Zipformer/Transducer ONNX** (sherpa-onnx model zoo) → `assets/models/asr_streaming/`.
3. `transcribe(pcm)` → text + `latencyMs` + RTF. Test EN & VI bằng file wav mẫu.
4. *(Sau demo)* thử thêm model streaming EN/VI khác để A/B WER/CER offline.

**Model ASR**: link tải + checksum: `…`

### 👤 Người Translate
1. Export **OPUS-MT `en-vi` & `vi-en`** (Marian) → **ONNX** (HuggingFace Optimum); quantize INT8 nếu cần.
2. Implement `Translator` bằng **ONNX Runtime Android** + tokenizer **SentencePiece** → `assets/models/mt/`.
3. `translate(text, src, tgt)` → text + `latencyMs`. Test cặp câu mẫu, đo BLEU sơ bộ.
4. *(Sau demo)* đánh giá **NLLB-200-distilled** cho đa ngữ (mở Mandarin/Korean → ăn điểm Innovation).

**Model MT**: link tải + checksum: `…`

---

## 5. Metrics (log ngay từ demo)

| Nhóm | Chỉ số |
|---|---|
| Tốc độ | **Latency E2E** (mic-stop → first-audio), latency + **RTF** từng stage (ASR/MT/TTS) |
| Tài nguyên | Model size, RAM peak, cold-start time |
| Chất lượng (vòng thi) | **WER** (ASR), **BLEU/COMET** (MT), **MOS** (TTS), pin (mAh/phút) |

- Log latency ra **Logcat** (tag `Metrics`) trong demo; tổng hợp vào **Google Sheet/CSV chung** theo build.

---

## 6. Definition of Done — demo tuần này

✅ Bấm-giữ nút → nói 1 câu **EN** → thấy transcript EN → bản dịch **VI** → **nghe** TTS VI
(và chiều ngược lại), chạy **offline** (bật airplane mode để chứng minh), có log latency trong Logcat,
build chạy trên **máy thật**.

---

## 7. Lộ trình sau demo (hướng cuộc thi)

- **7/2026** Tech spec submission — kiến trúc + bảng metrics.
- **8–9/2026** Prototype — port streaming ASR ONNX → **QNN / Qualcomm AI Hub** trên máy **Snapdragon**,
  thêm **VAD + streaming**, quantize INT8, hoàn thiện UX hội thoại.
- **10/2026** Field test (môi trường ồn, low-connectivity). **11/2026** Finale tại HCMC.
