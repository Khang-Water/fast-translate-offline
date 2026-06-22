# NHIỆM VỤ: XÂY DỰNG MODULE ASR CHO MÁY DỊCH OFFLINE ANDROID

Bạn là Senior Speech AI Engineer.

Nhiệm vụ của bạn là thiết kế và triển khai module ASR (Automatic Speech Recognition) cho ứng dụng máy dịch offline trên Android.

## Bối Cảnh Dự Án

Ứng dụng gồm 3 phần phát triển song song:

1. ASR Team
2. Translation Team
3. TTS Team

Tôi chỉ phụ trách ASR.

Yêu cầu bắt buộc:

* Không phụ thuộc trực tiếp vào Translation.
* Không phụ thuộc trực tiếp vào TTS.
* Không import code implementation từ module Translation hoặc TTS.
* Không tạo coupling giữa các module.
* Chỉ giao tiếp qua interface/DTO contract chung đã có trong repo.
* Không tự ý đổi contract chung nếu chưa có yêu cầu rõ ràng.

Mục tiêu là để các team phát triển song song, ít conflict khi merge source code.

---

## Contract Hiện Có Của Repo

Repo hiện đã có contract chung tại:

```text
app/src/main/java/com/example/translationapp/engine/Engines.kt
```

ASR phải implement interface hiện có:

```kotlin
package com.example.translationapp.engine

enum class Lang { EN, VI }

data class AsrResult(
    val text: String,
    val lang: Lang,
    val latencyMs: Long
)

interface AsrEngine {
    fun transcribe(
        pcm: ShortArray,
        sampleRate: Int,
        lang: Lang
    ): AsrResult
}
```

Không tạo interface ASR mới thay thế contract này nếu chưa được thống nhất với team.

Nếu cần thêm metadata như confidence, rtf, memory, thì tạo DTO metrics nội bộ trong package ASR trước. Chỉ sửa `AsrResult` chung khi có quyết định tích hợp toàn team.

---

## Ranh Giới Module ASR

ASR chỉ biết:

* Audio PCM đầu vào.
* Source language.
* Model ASR tương ứng.
* Transcript đầu ra.

ASR không được biết:

* Translator là gì.
* TTS là gì.
* UI hiển thị như thế nào.
* Target language dùng để dịch là gì.

ASR không được gọi:

* Translation.
* TTS.
* Network API.
* Cloud service.

ASR chỉ trả transcript qua `AsrResult`.

---

## User Flow Và Trách Nhiệm Của ASR

Người dùng chọn:

* Source Language
* Target Language

ASR chỉ quan tâm `Source Language`.

Ví dụ:

```text
Source = Vietnamese
Target = English
```

ASR chỉ load model Vietnamese.

Không load model English, Chinese, Korean nếu source không phải các ngôn ngữ đó.

UI Layer hoặc App Shell chịu trách nhiệm:

* Nút Start Recording.
* Nút Stop Recording.
* Xin quyền microphone.
* Thu âm bằng `AudioRecord`.
* Truyền PCM vào ASR.
* Gọi Translation/TTS sau khi có transcript.

ASR Team không sở hữu UI flow và không gọi các module sau ASR.

---

## Audio Boundary

Repo hiện đã có `AudioRecorder` riêng. Vì vậy ASR implementation nên nhận PCM đã thu sẵn:

```text
PCM16
Mono
16 kHz
ShortArray
```

ASR public contract:

```kotlin
fun transcribe(pcm: ShortArray, sampleRate: Int, lang: Lang): AsrResult
```

ASR không dùng streaming runtime. Với audio ngắn, xử lý sau khi UI đã thu xong audio và truyền toàn bộ PCM vào `transcribe(...)`. Với audio dài, có thể dùng progressive session để xử lý các rolling window đã hoàn chỉnh trong nền, nhưng mỗi lần inference vẫn là offline/batch trên một window audio hoàn chỉnh.

Không đưa `startRecording()` / `stopRecording()` vào interface ASR chung, vì như vậy ASR sẽ bị coupling với AudioRecord/UI lifecycle.

---

## Chiến Lược Audio Dài

ASR phải hỗ trợ 2 chế độ xử lý, vẫn theo kiểu non-streaming ASR runtime:

### Short Audio

Dùng cho câu ngắn hoặc vài câu ngắn.

```text
Record -> Stop -> transcribe toàn bộ PCM -> AsrResult
```

### Long Speech

Dùng cho đoạn nói dài khoảng 2-3 phút, ví dụ người dùng mô tả công trình cho sếp nước ngoài.

Không dùng streaming ASR thật. Không decode audio frame-by-frame. Không yêu cầu model/runtime streaming. Tuy nhiên để giảm latency sau khi người dùng nhả nút, ASR phải hỗ trợ **progressive background processing** bằng offline rolling window.

Luồng mong muốn:

```text
User hold Record
    -> AudioRecorder ghi audio vào cache file
    -> cứ đủ window thì ASR chạy offline trên rolling window ở background
    -> chỉ commit phần transcript ổn định, giữ lại tail chưa chắc
User release/Stop
    -> ASR xử lý tail cuối
    -> stitch transcript đã commit + tail
    -> trả AsrResult cuối cùng
```

Đây là **progressive non-streaming**, không phải streaming ASR:

```text
Streaming ASR thật:
  audio frame nhỏ -> stateful recognizer -> partial text realtime

Progressive non-streaming:
  audio window lớn -> offline recognizer nhiều lần -> commit text ổn định
```

Cấu hình mặc định:

```text
recordChunkMs = 15000
decodeWindowMs = 30000
windowStrideMs = 15000
audioBoundaryOverlapMs = 500
uncommittedTailMs = 8000-12000
uncommittedTailSentences = 1
```

Ý nghĩa:

* `recordChunkMs = 15000`: cứ khoảng 15s audio mới thì có thể kích hoạt xử lý nền.
* `decodeWindowMs = 30000`: mỗi lần offline ASR nhìn tối đa 30s audio để có đủ ngữ cảnh.
* `windowStrideMs = 15000`: cửa sổ kế tiếp trượt 15s, giúp giảm latency nhưng vẫn giữ context.
* `audioBoundaryOverlapMs = 500`: tránh rơi chữ ở biên audio.
* `uncommittedTail`: không chốt câu/đuôi cuối quá sớm, vì đây là vùng dễ thay đổi khi có thêm ngữ cảnh.

Không giữ toàn bộ long audio trong RAM nếu không cần. Ưu tiên ghi/cache ra file:

```text
cache/asr/session_<id>/
  audio.wav
  windows/
    window_000.wav
    window_001.wav
  transcripts/
    window_000.txt
    window_001.txt
    committed.txt
  final_transcript.txt
```

Nếu không cần lưu window file vật lý, có thể cắt window từ audio cache, nhưng vẫn phải tránh giữ nhiều bản copy PCM lớn cùng lúc.

Transcript commit/stitching phải xử lý ngữ cảnh tốt hơn nối chunk thô:

* Dùng stable-prefix matching giữa 2 cửa sổ liên tiếp.
* Dùng fuzzy suffix/prefix matching để bỏ text lặp ở biên.
* Giữ lại 1 câu cuối hoặc 8-12s cuối làm `uncommitted tail`.
* Chỉ commit text đã ổn định qua cửa sổ sau.
* Không dịch hoặc chốt semantic output theo từng audio window.
* Nếu model có timestamp/token time thì ưu tiên stitch theo timestamp.
* Nếu chưa có thuật toán khử trùng lặp tốt, dùng cách đơn giản và ghi rõ TODO.

ASR module chỉ trả transcript cuối cùng qua `AsrResult`. UI/Translation/TTS xử lý các bước sau.

Lưu ý tích hợp:

* `AsrEngine.transcribe(...)` vẫn là contract chung bắt buộc.
* Progressive session API có thể là API nội bộ của `feature_asr`, không thay thế contract chung.
* UI/App Shell có thể dùng progressive API để feed audio/cache trong lúc hold, nhưng ASR vẫn không sở hữu `AudioRecord`.

---

## Không Sử Dụng VAD

Không sử dụng:

* Silero VAD.
* WebRTC VAD.
* Endpoint Detection.

Luồng hoạt động do UI điều khiển:

```text
User nhấn Start Recording
    ↓
AudioRecorder thu PCM
    ↓
User nhấn Stop Recording
    ↓
Pipeline gọi AsrEngine.transcribe(pcm, 16000, sourceLang)
    ↓
ASR xử lý toàn bộ PCM, hoặc dùng progressive rolling-window result nếu app shell đã feed audio trong lúc hold
    ↓
ASR trả AsrResult cuối cùng
```

Không tự động detect speech.

Không tự động stop.

Không tự quyết định endpoint.

---

## Platform

* Android Studio
* Kotlin
* Min SDK 26+
* Offline 100%
* Không gọi API
* Không phụ thuộc Cloud
* Không phụ thuộc Internet lúc chạy app

Runtime ưu tiên:

* Sherpa-ONNX Android.
* ONNX model.
* Offline/batch ASR model phù hợp Android.

---

## ASR Models Mục Tiêu

### Vietnamese

Model ưu tiên:

```text
Zipformer Vietnamese 30M INT8
```

Mục tiêu:

* Offline/batch inference.
* Low latency.
* Production-oriented.

### English

Model ưu tiên:

```text
Parakeet hoặc Whisper/Zipformer English INT8 phù hợp Android offline
```

Mục tiêu:

* Offline/batch inference.
* Low latency sau khi người dùng bấm Stop.

### Chinese

Model ưu tiên:

```text
Zipformer Chinese INT8
```

### Korean

Model ưu tiên:

```text
Zipformer Korean INT8
```

Tất cả model phải hỗ trợ:

* ONNX.
* Android.
* Offline.
* Non-streaming/batch inference trên PCM đã thu xong.

Nếu một model chưa có bản Android/Sherpa-ONNX ổn định, ghi rõ trạng thái `BLOCKED` hoặc `TODO`, không fake kết quả.

---

## Package Structure Đề Xuất

Không tạo project Android mới.

Tạo package ASR trong app hiện tại:

```text
app/src/main/java/com/example/translationapp/feature_asr/

├── AsrEngineSherpa.kt
├── AsrRegistry.kt
├── ProgressiveAsrSession.kt
│
├── implementation/
│   ├── VietnameseAsrConfig.kt
│   ├── EnglishAsrConfig.kt
│   ├── ChineseAsrConfig.kt
│   └── KoreanAsrConfig.kt
│
├── runtime/
│   ├── SherpaOfflineRecognizer.kt
│   ├── SherpaModelConfig.kt
│   ├── AudioChunker.kt
│   ├── RollingWindowPlanner.kt
│   ├── StableTranscriptCommitter.kt
│   ├── TranscriptStitcher.kt
│   └── AsrMetrics.kt
│
├── cache/
│   ├── AsrSessionCache.kt
│   └── CachedAudioFile.kt
│
└── benchmark/
    ├── AsrBenchmarkRunner.kt
    └── AsrBenchmarkResult.kt
```

`AsrEngineSherpa` phải implement contract chung:

```kotlin
import com.example.translationapp.engine.AsrEngine
import com.example.translationapp.engine.AsrResult
import com.example.translationapp.engine.Lang

class AsrEngineSherpa(
    private val registry: AsrRegistry
) : AsrEngine {
    override fun transcribe(
        pcm: ShortArray,
        sampleRate: Int,
        lang: Lang
    ): AsrResult {
        // Load đúng model theo lang.
        // Nếu audio ngắn: chạy inference offline một lần.
        // Nếu audio dài và chưa có progressive session: dùng rolling-window offline.
        // Nếu audio dài và đã có progressive session: xử lý tail, stitch transcript.
        // Trả transcript cuối cùng.
    }
}
```

API progressive nội bộ có thể có dạng:

```kotlin
class ProgressiveAsrSession(
    private val lang: Lang,
    private val registry: AsrRegistry
) {
    fun appendPcm(pcm: ShortArray, sampleRate: Int)
    fun processAvailableWindows()
    fun finish(): AsrResult
    fun release()
}
```

Ràng buộc:

* API này không thay thế `AsrEngine`.
* API này không gọi Translation/TTS.
* API này không sở hữu `AudioRecord`; UI/App Shell truyền PCM hoặc audio cache vào.

---

## Registry Pattern

Registry chỉ chọn ASR model theo source language.

Ví dụ:

```kotlin
class AsrRegistry(
    private val appContext: Context
) {
    fun getRecognizer(lang: Lang): SherpaOfflineRecognizer {
        return when (lang) {
            Lang.VI -> vietnameseRecognizer()
            Lang.EN -> englishRecognizer()
        }
    }
}
```

Lưu ý:

* Contract hiện tại chỉ có `Lang.EN` và `Lang.VI`.
* Nếu muốn thêm Chinese/Korean, phải mở rộng `Lang` chung cùng team.
* Không tự thêm enum riêng rồi ép pipeline dùng enum đó.
* Không load tất cả model khi app khởi động.
* Lazy-load đúng model theo source language.
* Cache recognizer nếu cần, nhưng phải có `release()` nội bộ để tránh giữ native memory quá lâu.

---

## Model Assets

Model không commit vào git.

Đặt model tại:

```text
app/src/main/assets/models/asr/
  vi/
  en/
  zh/
  ko/
```

Ví dụ:

```text
app/src/main/assets/models/asr/vi/
  encoder.onnx
  decoder.onnx
  joiner.onnx
  tokens.txt
```

Nếu Sherpa-ONNX yêu cầu copy assets ra disk trước khi init native runtime, tạo helper nội bộ trong `feature_asr/runtime/`.

Nên thêm script tải model riêng:

```text
scripts/setup-asr-models.sh
```

Script phải:

* Tải model đúng version.
* Giải nén vào `app/src/main/assets/models/asr/...`.
* In checksum hoặc hướng dẫn kiểm checksum.
* Không overwrite model tùy tiện nếu đã tồn tại.

---

## Threading Requirement

Không block UI Thread.

Thiết kế mong muốn:

```text
UI Thread
    ↓
AudioRecorder / App Shell
    ↓
ASR Inference Dispatcher
    ↓
Sherpa-ONNX Runtime
    ↓
AsrResult
```

ASR implementation phải chạy inference trên background dispatcher/thread.

Không tạo partial transcript callback cho UI, không xử lý streaming frame theo realtime, không tự endpoint. Progressive mode chỉ chạy offline recognizer trên rolling windows lớn và commit transcript ổn định trong nền. Luồng tích hợp chung vẫn giữ rõ:

```text
PCM in -> AsrResult out
```

---

## Performance Target

Mục tiêu đo trên máy thật:

* Short audio final result after stop: < 1000 ms.
* Long speech 2-3 phút: xử lý rolling-window trong nền, không block UI.
* Stop latency cho long speech: chỉ còn tail processing + stitching, mục tiêu < 1000-2000 ms nếu phần lớn window đã xử lý xong.
* RTF: < 0.5.
* RAM: < 500 MB / loaded model.
* CPU: < 50%.
* APK tăng thêm: < 200 MB / model.

Nếu chưa đạt, log số đo thật và ghi rõ nguyên nhân. Không fake benchmark.

---

## Logging Bắt Buộc

Log với tag:

```text
Metrics
```

Log tối thiểu:

* Language.
* Model load time.
* Audio duration.
* Window count nếu audio dài.
* Window duration/stride/overlap nếu audio dài.
* Committed transcript length nếu progressive mode.
* Tail processing time khi Stop.
* Total inference time.
* RTF.
* Approx memory usage.
* Transcript length.

Ví dụ:

```text
ASR lang=VI load=920ms audio=2400ms infer=780ms rtf=0.32 chars=18
ASR lang=VI audio=180000ms windows=11 window=30000ms stride=15000ms overlap=500ms tail=840ms infer=54000ms rtf=0.30 chars=1840
```

---

## Benchmark Tool

Tạo benchmark riêng trong:

```text
feature_asr/benchmark/
```

Output CSV:

```text
language,audio_file,audio_ms,window_count,window_ms,stride_ms,overlap_ms,tail_ms,inference_ms,rtf,ram_mb,cpu_percent,transcript,accuracy_note
```

Benchmark phải chạy trên dữ liệu thật hoặc file wav mẫu thật.

Không tạo mock/fake benchmark artifact.

---

## Deliverables

1. `AsrEngineSherpa` implement `com.example.translationapp.engine.AsrEngine`.
2. `AsrRegistry` lazy-load model theo source language.
3. Runtime Sherpa-ONNX offline.
4. Progressive non-streaming rolling-window ASR cho long speech.
5. Cache audio/session cho đoạn nói dài.
6. Stable transcript commit + stitching cho kết quả cuối.
7. Model folder convention cho ASR.
8. Script setup model ASR nếu cần.
9. Benchmark tool xuất CSV.
10. Logging metrics với tag `Metrics`.
11. Documentation cách tải model, build, test.
12. Không phụ thuộc Translation.
13. Không phụ thuộc TTS.
14. Không đổi contract chung nếu chưa được thống nhất.

---

## Definition Of Done

Module ASR được xem là xong khi:

* Build Android pass.
* App có thể dùng `AsrEngineSherpa` thay cho `StubAsrEngine`.
* Với source `VI`, chỉ model Vietnamese được load.
* Với source `EN`, chỉ model English được load.
* Audio ngắn chạy được bằng một lần offline inference.
* Audio dài 2-3 phút được xử lý bằng progressive rolling window.
* Cấu hình mặc định: `decodeWindowMs=30000`, `windowStrideMs=15000`, `audioBoundaryOverlapMs=500`.
* Không commit phần đuôi chưa ổn định quá sớm; giữ 1 câu cuối hoặc 8-12s làm uncommitted tail.
* Long speech không block UI và không giữ nhiều bản copy PCM lớn trong RAM.
* Chạy offline 100%.
* Không gọi network.
* Không gọi Translation/TTS.
* Có log latency/RTF thật.
* Có benchmark CSV thật.
* Nếu Chinese/Korean chưa được contract chung hỗ trợ, ghi rõ là cần mở rộng `Lang` trước khi tích hợp.

Ưu tiên Clean Architecture và Dependency Inversion, nhưng không phá contract hiện có của repo.
