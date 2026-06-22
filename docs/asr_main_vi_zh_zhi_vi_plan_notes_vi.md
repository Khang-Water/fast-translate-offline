# Ghi chú kế hoạch VI-ZH/ZH-VI cho asr-main

> **Cập nhật 2026-06-18:** sau commit `9ce16de` (`Merge multi-opus into main`),
> nhánh `main` không còn là baseline raw-PCM/full-audio cũ. `main` hiện đã mang
> kiến trúc live interpreter từ `multi-opus`: streaming ASR, semantic VAD,
> VI<->ZH qua English pivot, TTS local, AEC/playback guard, và live direction
> hotswap (`3399e0e`). Phần bên dưới là ghi chú lịch sử cho thời điểm `asr-main`
> còn là nhánh streaming chính.

## Trạng thái hiện tại sau merge

Luồng sản phẩm hiện tại nên được hiểu là:

```text
Mic -> Streaming ASR -> semantic turn -> MT/English pivot -> TTS -> Speaker
```

Vì vậy, nếu tiếp tục cải thiện VI-ZH/ZH-VI sau `9ce16de`, hãy bắt đầu từ
`main`/`multi-opus` hiện tại, không quay lại so sánh cũ giữa `asr-main` và
baseline `main` raw PCM.

`asr-main` là nhánh phát triển streaming ASR. Vì vậy flow mới phải giữ nguyên đường đi:

```text
Mic hoặc WAV -> Streaming ASR -> MT context buffer -> MT -> Streaming TTS
```

Không quay lại kiểu xử lý raw PCM trọn lượt của nhánh `main`.

Phần lấy từ `main`:

- `SupportedFlow` để chọn source/target rõ ràng.
- VI-ZH và ZH-VI placeholder flow để kiểm tra wiring khi chưa có đầy đủ model thật.
- TTS warm-up để giảm độ trễ lượt phát đầu, nhưng phải chạy nền và không làm crash startup.

Phần giữ từ `asr-main`:

- `StreamingAsrSession`.
- `MtContextBuffer`.
- `runFromAsr(...)`.
- Log partial/final/MT signal phục vụ benchmark streaming.

Trạng thái hiện tại:

| Flow | ASR | MT | TTS | Ý nghĩa |
|---|---|---|---|---|
| EN -> VI | Streaming ASR thật | MT thật nếu model có sẵn | TTS VI thật | Flow sản phẩm chính |
| VI -> EN | Streaming ASR thật | MT thật nếu model có sẵn | TTS EN thật | Flow sản phẩm chính |
| VI -> ZH | Streaming ASR VI thật | Placeholder MT | TTS ZH thật nếu model có sẵn | Kiểm tra wiring VI sang tiếng Trung |
| ZH -> VI | Placeholder ASR | Placeholder MT | TTS VI thật | Kiểm tra wiring chiều Trung sang Việt |

Khi có model thật cho VI-ZH/ZH-VI, cần benchmark lại riêng. Không dùng số liệu EN/VI hiện tại để kết luận chất lượng tiếng Trung.
