# Review Context — Piper TTS Demo Feature

> **Historical note updated 2026-06-18:** this review context describes the old
> TTS-demo branch before the current live-interpreter UI. Current `main` has both
> a Live Session button and a Push-To-Talk button, sharing the ASR -> MT -> TTS
> stack with different capture/playback timing.

> Đưa file này cho reviewer (Codex 5.5, high reasoning). Mục tiêu: review toàn bộ
> feature TTS demo + streaming + metrics đã thêm trên branch `demo/tts-app`.
> Tất cả thay đổi đang ở **working tree (chưa commit)**.

## 1. Bối cảnh & mục tiêu

Repo `Translationapp`: app Android (Kotlin, View-based, minSdk 26, compileSdk 36,
AGP 9.2.1, Gradle 9.4.1, JDK 17). Vốn là khung push-to-talk dịch giọng nói
ASR → MT → TTS với 3 engine theo interface contract (`engine/Engines.kt`), hiện
chạy bằng các Stub.

**Task đột xuất:** dựng app **demo chỉ TTS Piper** (text → giọng nói), tạm ẩn
ASR/MT/push-to-talk, **giữ nguyên code cũ** để phát triển tiếp sau demo. Sau đó
thêm **TTS streaming** (đo time-to-first-audio) và **bộ metrics** (RTF, throughput,
RAM, model size, cold-start).

Engine TTS dùng **sherpa-onnx OfflineTts** (AAR `app/libs/sherpa-onnx-1.13.2.aar`,
đã có sẵn trong repo) chạy voice Piper VITS `.onnx` — KHÔNG build `piper1-gpl`
native. Lý do: AAR đã tích hợp, chạy đúng voice Piper, không cần NDK.

## 2. Phạm vi thay đổi

Mới:
- `app/src/main/java/.../ui/TtsDemoActivity.kt` — màn hình demo TTS-only.
- `app/src/main/java/.../audio/StreamingAudioPlayer.kt` — AudioTrack MODE_STREAM.
- `app/src/main/res/layout/activity_tts_demo.xml` — layout demo.

Sửa:
- `engine/TtsEngineSherpa.kt` — hiện thực thật (trước là stub `NotImplementedError`):
  copy model assets→disk, OfflineTts theo Lang, `synthesize`, `synthesizeStreaming`
  (callback, đo TTFA), `warmUp`, `modelLoadMs`, `modelSizeBytes`. + `StreamMetrics`.
- `app/src/main/AndroidManifest.xml` — `TtsDemoActivity` thành LAUNCHER; `MainActivity`
  giữ lại nhưng `exported=false`, bỏ LAUNCHER.
- `app/build.gradle.kts` — thêm `freeCompilerArgs += -Xlambdas=class, -Xsam-conversions=class`.
- `scripts/setup-libs.sh` — tải + giải nén 2 voice Piper vào `assets/models/tts/{en,vi}/`.
- `res/values/strings.xml` — string demo.

KHÔNG đụng (giữ để phát triển tiếp): `Stubs.kt`, `PipelineOrchestrator.kt`,
`AudioRecorder.kt`, `AudioPlayer.kt`, `MainActivity.kt`, `TranscriptAdapter.kt`,
`Engines.kt`, layout/adapter cũ.

## 3. Quyết định kỹ thuật + lý do (để reviewer hiểu, không phải bug)

1. **sherpa-onnx OfflineTts thay vì piper1-gpl native** — AAR sẵn có, không build NDK,
   cùng voice `.onnx`, ship nhanh cho demo.
2. **copyDataDir (assets → filesDir):** espeak-ng (Piper dùng phoneme hoá) mở file
   bằng đường dẫn **thật** trên disk, KHÔNG đọc trực tiếp từ assets. Vì vậy phải copy
   cả thư mục model ra `filesDir` rồi truyền absolute path, `assetManager = null`.
   Trước khi sửa, dùng assetManager + asset-relative dataDir → **native SIGABRT**
   ("copy the espeak-ng-data directory…"). Đây là pattern chính thức của sherpa demo.
3. **`-Xlambdas=class` + `-Xsam-conversions=class`:** Kotlin 2.0 mặc định lambda kiểu
   `invokedynamic` → synthetic lambda thiếu bridge method boxed-return. sherpa JNI gọi
   `callback.invoke([F)Ljava/lang/Integer;` → `NoSuchMethodError` → abort. Ép compile
   lambda kiểu class để sinh bridge. **Cần cho mọi sherpa callback** (ASR streaming sau).
4. **Guard exception trong callback streaming** (`runCatching { onChunk(...) }`): callback
   chạy trong JNI; exception lọt qua biên JNI làm abort process.
5. **Check asset tồn tại trước khi init** (`ensureOnDisk` ném `IllegalStateException`):
   native abort không catch được bằng try/catch JVM, nên fail mềm trước khi gọi native.

## 4. Build & chạy (verify)

```bash
bash scripts/setup-libs.sh          # tải AAR (nếu thiếu) + 2 voice vào assets
# build/install (JDK của Android Studio):
JAVA_HOME='D:\Android Studio\jbr' ./gradlew :app:installDebug
```
App mở thẳng "Piper TTS Demo": chọn VI/EN → gõ text → **Đọc** → nghe + 7 dòng metrics.
Logcat tag `Metrics`.

## 5. Kết quả đo (emulator Pixel_4_XL, x86_64 — KHÔNG đại diện perf máy thật)

```
TTS-stream lang=VI ttfa=330–568ms total≈3900ms audio≈3300ms rtf≈1.16
chunks=3 sr=22050 chars=77 load≈1959ms model=63MB pss≈186MB native≈130MB
```
Streaming phát câu đầu sau ~330–568ms thay vì chờ ~3900ms synth hết.

## 6. ĐIỂM CẦN REVIEWER SOI (nghi ngờ / chưa chắc)

- **Native resource leak:** `OfflineTts` giữ native pointer, **không gọi `release()`**
  bao giờ. `engines` map (tối đa 2) dùng `applicationContext`, sống suốt process.
  Rotation/recreate Activity có rò không? Cần `release()` ở vòng đời nào?
- **Thread-safety:** `ttsFor()` `@Synchronized` nhưng `modelLoadMs()`/`modelSizeBytes()`
  đọc `loadMs`/file không sync. `engines`/`loadMs` là `mutableMapOf` thường. Có race?
- **StreamingAudioPlayer.stop():** gọi `track.stop()` rồi `release()` ngay — MODE_STREAM
  có thể **cắt đuôi audio** (chưa phát hết buffer)? Có cần đợi drain?
- **Playback chặn synth:** `onChunk` ghi AudioTrack blocking **trên chính thread JNI**
  đang sinh audio → playback và synth nối tiếp, không chồng lấn. Ảnh hưởng TTFA/throughput?
  Nên tách thread tiêu thụ (queue) không?
- **copyAssetDir phân loại file/dir** bằng `assets.list(path).isEmpty()`: thư mục assets
  RỖNG sẽ bị coi là file → `assets.open(dir)` lỗi. espeak-ng-data có thư mục rỗng không?
- **Marker `.ready`:** nếu copy fail giữa chừng (crash), file lẻ còn lại, lần sau re-copy
  đè lên — có để lại file rác/khác phiên bản không? Cần copy ra temp rồi rename?
- **Coroutine/lifecycle:** `lifecycleScope.launch` cho synth dài; nếu Activity destroy
  giữa chừng, `StreamingAudioPlayer` đã `start()` có được `stop()` (finally) đúng không?
  Có rò AudioTrack?
- **RAM metric:** đọc PSS/native **1 lần sau synth** (không phải peak). Hợp lý cho demo?
- **APK 150MB+** do gom `.so` cả 4 ABI + 2 model 63MB trong assets. `abiFilters` nên thêm?
- **`OfflineTtsConfig.maxNumSentences=1` (mặc định):** mỗi câu = 1 chunk → ảnh hưởng
  chunk count & TTFA. Đúng ý đồ streaming?
- Lỗi `synthesize()` (non-streaming) còn dùng ở đâu không? (hiện activity chỉ dùng streaming)

## 7. Ngoài phạm vi (đừng review)

- `Stubs.kt`, `PipelineOrchestrator.kt`, `AudioRecorder.kt`, `MainActivity.kt`,
  `Engines.kt` — code cũ giữ nguyên, không sửa.
- WER/BLEU/MOS/power metrics — bỏ (cần reference/người/đo ngoài).
- Phần ASR/MT — chưa làm, ngoài demo.
