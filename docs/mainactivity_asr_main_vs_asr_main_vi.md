# So sánh phần ASR của MainActivity giữa origin/main và asr-main

> **Historical note updated 2026-06-18:** this document was written before
> `9ce16de` (`Merge multi-opus into main`). It is still useful as a record of
> why the team moved away from full-audio ASR, but its old statements about
> `origin/main` are no longer current. After `9ce16de`, `main` contains the
> multi-opus live interpreter path: streaming ASR, semantic turn boundaries,
> per-segment MT/TTS, echo protection, resident reverse-flow preload, and live
> direction hotswap from `3399e0e`.

## Current Status After `9ce16de`

Current `main` is no longer the old full-audio baseline described below.

```text
Mic
-> StreamingAsrSession
-> ASR partial/final events
-> semantic turn finalization
-> per-segment MT/TTS
-> DeferredAudioSink / StreamingAudioPlayer
```

The old comparison should now be read as:

| Lineage | Meaning now |
|---|---|
| Old `origin/main` in this doc | Historical full-audio baseline before multi-opus landed. |
| `asr-main` in this doc | Historical streaming-ASR branch direction. |
| Current `main` after `9ce16de` | Multi-opus live interpreter architecture, including live hotswap and low-memory ONNX policy. |

The architectural conclusion changed: work that needs the production live
interpreter should start from current `main` or `multi-opus`, not from the old
full-audio `origin/main` baseline described in the historical sections.

## Phạm vi so sánh

So sánh này chỉ xét phần ASR trong `MainActivity`, không đánh giá chi tiết phần MT và TTS.

Trên `origin/main`, app hiện có 1 Android application module và 4 Activity:

| Activity | Vai trò |
|---|---|
| `MainActivity` | Màn hình chính, có launcher |
| `AsrDemoActivity` | Demo ASR riêng |
| `AsrTtsDemoActivity` | Demo ASR + TTS |
| `TtsDemoActivity` | Demo TTS riêng |

Phần dưới đây tập trung vào `MainActivity`.

## Tổng quan khác biệt

`origin/main` vẫn xử lý ASR theo kiểu **record full audio trước, sau đó mới chạy ASR**.

`asr-main` đã chuyển `MainActivity` sang **streaming ASR thật**: trong lúc user giữ mic, audio được đọc theo chunk và feed liên tục vào `StreamingAsrSession`.

| Nhánh | Cách chạy ASR trong MainActivity | Trạng thái streaming |
|---|---|---|
| `origin/main` | Thu toàn bộ PCM xong rồi gọi pipeline ASR/MT/TTS một lần | Chưa streaming trong MainActivity |
| `asr-main` | Feed audio chunk vào `StreamingAsrSession` trong lúc đang ghi âm | Đã streaming ASR trong MainActivity |

## MainActivity trên origin/main

Luồng ASR hiện tại:

```text
User giữ mic
→ AudioRecorder.start()
→ readUntilStopped() thu toàn bộ PCM
→ user nhả mic
→ orchestrator.run(pcm, sampleRate, selectedFlow)
→ ASR chạy một lần trong PipelineOrchestrator
→ MT
→ TTS
```

Đặc điểm chính:

- `MainActivity` import và dùng `AsrEngineSherpa`.
- `PipelineOrchestrator` nhận đủ 3 engine: ASR, MT, TTS.
- ASR chỉ chạy sau khi user nhả mic và toàn bộ PCM đã được thu xong.
- Không có ASR partial event.
- Không có ASR final segment realtime.
- Không có streaming transcript cache trong `MainActivity`.
- Không có `StreamingAsrSession` trong `MainActivity`.
- ASR output đi thẳng vào pipeline MT/TTS qua `orchestrator.run(...)`.

Ý nghĩa:

- Luồng đơn giản, dễ hiểu.
- Nhưng không tận dụng được streaming ASR trong màn hình chính.
- Không có dữ liệu partial/final segment để tối ưu context trước MT.
- Latency end-to-end sẽ chịu chi phí “thu xong mới xử lý”.

## MainActivity trên asr-main

Luồng ASR hiện tại:

```text
User giữ mic
→ AudioRecorder.start()
→ tạo StreamingTranscriptCache
→ tạo StreamingAsrSession
→ session.prepare()
→ readUntilStopped(onChunk = session.acceptPcm(...))
→ user nhả mic
→ session.finish()
→ orchestrator.runFromAsr(result, src)
→ MT
→ TTS
```

Đặc điểm chính:

- `MainActivity` không còn truyền ASR engine vào `PipelineOrchestrator`.
- ASR được xử lý trực tiếp bằng `StreamingAsrSession`.
- Audio được feed theo chunk trong lúc user đang nói.
- Có `StreamingAsrEvent` cho partial/final segment.
- Có `StreamingTranscriptCache` để ghi log streaming.
- Có `currentStreamingSession` để quản lý lifecycle.
- `onDestroy()` có release streaming session và recorder.
- Sau `session.finish()`, kết quả ASR cuối cùng được đưa vào pipeline bằng `orchestrator.runFromAsr(...)`.

Ý nghĩa:

- Đây là nền đúng để phát triển streaming ASR production.
- Có thể quan sát partial/final ASR event.
- Có thể thêm logic context buffer trước khi gửi text sang MT.
- Kiến trúc ASR đã tách khỏi `PipelineOrchestrator` rõ hơn.

## Điểm quan trọng về ASR → MT hiện tại trên asr-main

Dù `asr-main` đã có streaming ASR, `MainActivity` hiện vẫn chưa dùng ASR final segments để gọi MT realtime.

Hiện tại:

```text
StreamingAsrSession emits partial/final events
→ MainActivity chỉ log event
→ session.finish() trả AsrResult cuối
→ orchestrator.runFromAsr(result, src)
```

Tức là:

- ASR đã streaming.
- Nhưng MT vẫn nhận text sau khi user nhả mic.
- ASR final/mtSignal hiện chưa được dùng làm input trực tiếp cho MT trong `MainActivity`.
- Đây là vị trí phù hợp để thêm `MT context buffer`.

## Bảng so sánh chi tiết

| Hạng mục | origin/main | asr-main |
|---|---|---|
| Binding layout | `ActivityMainBinding` | `ActivityInterpreterBinding` |
| Ngôn ngữ | Dùng `SupportedFlow` | Dùng `srcLang` và `opposite(srcLang)` |
| ASR engine trong orchestrator | Có `AsrEngineSherpa(asrRegistry)` | Không truyền ASR engine vào orchestrator |
| Cách thu âm | Thu toàn bộ PCM | Đọc chunk trong lúc ghi âm |
| Cách chạy ASR | Sau khi nhả mic | Trong lúc user đang nói |
| Streaming ASR session | Không có | Có `StreamingAsrSession` |
| Partial ASR event | Không có | Có |
| Final ASR event | Không có | Có |
| Streaming transcript cache | Không có | Có |
| MT nhận input khi nào | Sau khi ASR full-audio xong | Sau `session.finish()` |
| MT realtime theo ASR segment | Chưa có | Chưa có, mới log ASR event |
| Phù hợp để thêm context buffer | Không thuận lợi | Phù hợp |

## Kết luận hiện trạng

Tại thời điểm tài liệu lịch sử này được viết, `origin/main` là baseline app chính nhưng phần ASR trong `MainActivity` vẫn là kiểu non-streaming ở cấp UI/pipeline: thu xong rồi xử lý.

`asr-main` là nhánh đã port phần streaming ASR vào `MainActivity`. Đây là nhánh phù hợp để tiếp tục phát triển các cải tiến như:

- streaming ASR partial/final display,
- log transcript streaming,
- context-aware ASR segmentation,
- MT context buffer trước khi gửi sang MT,
- giảm lỗi gửi nửa câu sang MT.

## Đề xuất cho bước tiếp theo

Nếu mục tiêu là cải thiện “không mất ngữ cảnh trước khi đưa text sang MT”, nên làm trên `asr-main`.

Pipeline đề xuất:

```text
AudioRecorder chunks
→ StreamingAsrSession
→ StreamingAsrEvent partial/final
→ MT context buffer
→ PipelineOrchestrator.runFromAsr(...)
→ MT
→ TTS
```

Không nên chỉ port lại logic từ `origin/main`, vì `origin/main` chưa có streaming ASR trong `MainActivity`.

Điểm cần làm tiếp trên `asr-main`:

1. Giữ ASR partial/final event để UI/log realtime.
2. Không gửi raw ASR final segment trực tiếp sang MT.
3. Thêm `MT context buffer` để gom các segment ngắn/cụt.
4. Chỉ gửi sang MT khi text đủ ngữ cảnh hoặc user stop/flush.
5. Log before/after để teammate MT kiểm tra input thực tế.

## Tóm tắt một câu

`origin/main` là full-audio ASR pipeline; `asr-main` đã có streaming ASR trong `MainActivity`, nhưng MT hiện vẫn nhận kết quả cuối sau `session.finish()`, nên bước tiếp theo hợp lý là thêm context buffer giữa ASR final events và MT.
