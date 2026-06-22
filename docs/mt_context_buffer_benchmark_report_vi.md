# Báo cáo benchmark MT context buffer - 08/06/2026

## 1. Mục tiêu

Báo cáo này đánh giá việc thêm **MT context buffer** giữa ASR streaming và MT.

Mục tiêu không phải đo chất lượng model MT, mà đo xem input đưa sang MT có tốt hơn không:

- Ít bị cắt nửa câu hơn.
- Ít đoạn quá ngắn hơn.
- Ít đoạn kết thúc bằng từ cụt nghĩa hơn.
- Gom được các ASR final segment liên tiếp thành context segment đủ nghĩa hơn.
- Giữ latency tăng thêm ở mức có thể kiểm soát.

Pipeline được benchmark:

```text
ASR final segment -> raw MT input
ASR final segment -> MT context buffer -> buffered MT input
```

## 2. Dữ liệu benchmark

| Hạng mục | Giá trị |
|---|---|
| Nguồn dữ liệu | Benchmark ASR streaming Android 300 EN + 300 VI |
| Tổng transcript logs | 600 |
| Mẫu có ASR/MT signal không rỗng | 554 |
| English có output | 254 mẫu |
| Vietnamese có output | 300 mẫu |
| Raw ASR final segments | 1249 |
| Buffer config | minWords=7, maxContextMs=10000 |

Lưu ý: English có 46/300 blank transcripts từ benchmark ASR trước đó, nên chỉ 254 mẫu English có MT signal để benchmark context buffer.

## 3. Kết quả tổng quan

| Metric | Raw ASR final | Buffered MT context | Cải thiện |
|---|---:|---:|---:|
| MT input segments | 1249 | 1013 | Giảm 236 segment (-18.9%) |
| Avg segments / sample | 2.2545 | 1.8285 | Ít mảnh hơn |
| Avg words / segment | 9.7134 | 11.9763 | Tăng 23.3% |
| Weak-ending segments | 130/1249 (10.4%) | 80/1013 (7.9%) | Giảm 24.1% relative |
| Short segments (<5 words) | 295/1249 (23.6%) | 103/1013 (10.2%) | Giảm 57.0% relative |
| Grouped outputs | 0 | 217 | Gom được 217 MT inputs |
| Recovered weak/short raw segments | 0 | 249 | 249 raw bad segments được hấp thụ vào context dài hơn |
| Avg added wait for grouped outputs | 0 ms | 4175.3 ms | Tradeoff latency |
| P95 added wait for grouped outputs | 0 ms | 6000 ms | Chưa vượt quá cap segment hiện tại |

Kết luận tổng quan:

- Buffer có ích rõ nhất ở việc giảm **short segments**: từ 23.6% xuống 10.2%.
- Buffer giảm **weak-ending segments**: từ 10.4% xuống 7.9%.
- Buffer gom 217 output từ nhiều ASR final segments, nghĩa là nhiều đoạn trước đây bị tách mỏng nay được đưa sang MT cùng nhau.
- Tradeoff chính là thêm thời gian chờ context: trung bình 4.18 giây trên các output được gom, p95 là 6 giây.

## 4. Kết quả English

| Metric | Raw ASR final | Buffered MT context | Cải thiện |
|---|---:|---:|---:|
| Samples có output | 254 | 254 | Không đổi |
| MT input segments | 454 | 393 | Giảm 61 segment (-13.4%) |
| Avg segments / sample | 1.7874 | 1.5472 | Ít mảnh hơn |
| Avg words / segment | 10.2137 | 11.7990 | Tăng 15.5% |
| Median words / segment | 10.0 | 11.0 | Tăng |
| P95 words / segment | 20 | 22 | Vẫn không quá dài |
| Weak-ending segments | 84/454 (18.5%) | 60/393 (15.3%) | Giảm 17.5% relative |
| Short segments (<5 words) | 100/454 (22.0%) | 57/393 (14.5%) | Giảm 34.1% relative |
| Grouped outputs | 0 | 56 | Gom được 56 MT inputs |
| Recovered weak/short raw segments | 0 | 72 | 72 raw bad segments được hấp thụ |
| Avg added wait for grouped outputs | 0 ms | 4523.3 ms | Tradeoff latency |
| P95 added wait for grouped outputs | 0 ms | 6000 ms | Chấp nhận được cho bản buffer đầu |

### English flush reasons

| Reason | Count | Ý nghĩa |
|---|---:|---|
| ReadyContext | 252 | Đủ context theo rule |
| UserStop | 126 | Gửi khi người dùng dừng / hết utterance |
| MaxDuration | 15 | Forced-send để không treo pipeline |

Đánh giá English:

- Buffer không giải quyết chất lượng ASR English, nhưng giúp input sang MT bớt vụn hơn.
- Điểm cải thiện lớn nhất là giảm short segments từ 22.0% xuống 14.5%.
- Weak-ending vẫn còn 15.3%, chủ yếu vì một số utterance kết thúc thật sự ở cuối recording hoặc bị ASR nhận thiếu; buffer không thể tự tạo context không tồn tại.
- Đây là cải thiện hữu ích nhưng chưa phải tối ưu cuối cùng cho English. Bước sau nên manual review 50 mẫu EN để tune weak-ending dictionary và maxContextMs.

## 5. Kết quả Vietnamese

| Metric | Raw ASR final | Buffered MT context | Cải thiện |
|---|---:|---:|---:|
| Samples có output | 300 | 300 | Không đổi |
| MT input segments | 795 | 620 | Giảm 175 segment (-22.0%) |
| Avg segments / sample | 2.6500 | 2.0667 | Ít mảnh hơn |
| Avg words / segment | 9.4277 | 12.0887 | Tăng 28.2% |
| Median words / segment | 9.0 | 11.0 | Tăng |
| P95 words / segment | 19 | 21 | Vẫn không quá dài |
| Weak-ending segments | 46/795 (5.8%) | 20/620 (3.2%) | Giảm 44.3% relative |
| Short segments (<5 words) | 195/795 (24.5%) | 46/620 (7.4%) | Giảm 69.8% relative |
| Grouped outputs | 0 | 161 | Gom được 161 MT inputs |
| Recovered weak/short raw segments | 0 | 177 | 177 raw bad segments được hấp thụ |
| Avg added wait for grouped outputs | 0 ms | 4054.3 ms | Tradeoff latency |
| P95 added wait for grouped outputs | 0 ms | 6000 ms | Chấp nhận được cho bản buffer đầu |

### Vietnamese flush reasons

| Reason | Count | Ý nghĩa |
|---|---:|---|
| ReadyContext | 511 | Đủ context theo rule |
| UserStop | 87 | Gửi khi người dùng dừng / hết utterance |
| MaxDuration | 22 | Forced-send để không treo pipeline |

Đánh giá Vietnamese:

- Buffer cải thiện Vietnamese rõ hơn English.
- Short segments giảm mạnh từ 24.5% xuống 7.4%.
- Weak-ending giảm từ 5.8% xuống 3.2%.
- Avg words / segment tăng từ 9.43 lên 12.09, nghĩa là MT nhận ngữ cảnh đầy đủ hơn nhưng vẫn không quá dài.

## 6. Vì sao buffer có ích

Ví dụ từ benchmark:

```text
Raw segment 1:
PASSIVE SOLAR IS SOMETHING THAT WAS DEVELOPED AND DESIGNED IN THE NINETEEN SIXTY SEVENTIES AND IT WAS A

Raw segment 2:
AT THE TIME BUT IT'S NOT A PASSIVE HOUSE

Buffered MT input:
PASSIVE SOLAR IS SOMETHING THAT WAS DEVELOPED AND DESIGNED IN THE NINETEEN SIXTY SEVENTIES AND IT WAS A AT THE TIME BUT IT'S NOT A PASSIVE HOUSE
```

Nếu gửi raw segment 1 thẳng sang MT, câu kết thúc bằng `A`, thiếu ngữ cảnh rõ ràng. Buffer giữ lại và gom với segment sau, giúp MT nhận đoạn có nghĩa hơn.

## 7. Tradeoff

| Tradeoff | Số liệu | Đánh giá |
|---|---:|---|
| Avg added wait khi buffer gom segment | 4175.3 ms | Có tăng latency, nhưng chỉ áp dụng cho output được gom |
| P95 added wait | 6000 ms | Vẫn nằm trong cap segment hiện tại |
| MaxDuration forced-send | 37/1013 output | Có cơ chế chống treo pipeline |
| Output quá ngắn sau buffer | 103/1013 (10.2%) | Còn nhưng giảm mạnh so với raw 23.6% |

Kết luận tradeoff:

- Buffer đánh đổi latency để lấy ngữ cảnh tốt hơn.
- Với mục tiêu “không mất ngữ cảnh trước khi đưa text sang MT”, tradeoff này hợp lý hơn việc gửi raw ASR final ngay lập tức.
- Nếu cần low-latency hơn cho live mode, có thể tạo mode riêng với maxContextMs thấp hơn; còn mode chất lượng nên dùng config benchmark hiện tại.

## 8. Kết luận

MT context buffer **có cải thiện đo được** trên cả English và Vietnamese.

Kết quả quan trọng nhất:

- Toàn bộ: short segments giảm từ 23.6% xuống 10.2%.
- Toàn bộ: weak-ending segments giảm từ 10.4% xuống 7.9%.
- English: short segments giảm từ 22.0% xuống 14.5%.
- Vietnamese: short segments giảm từ 24.5% xuống 7.4%.
- Buffer gom được 217 MT inputs từ nhiều ASR final segments.
- 249 raw weak/short segments được hấp thụ vào context dài hơn.

Điều này chứng minh buffer không chỉ là thay đổi kiến trúc; nó trực tiếp làm input sang MT ít vụn và ít cụt nghĩa hơn.

## 9. Artifact benchmark

| File | Nội dung |
|---|---|
| `benchmark/results/mt_context_buffer_300x2_20260608_final/summary.md` | Summary benchmark tự động |
| `benchmark/results/mt_context_buffer_300x2_20260608_final/metrics.json` | Metrics machine-readable |
| `benchmark/results/mt_context_buffer_300x2_20260608_final/raw_mt_segments.csv` | Raw ASR final segments trước buffer |
| `benchmark/results/mt_context_buffer_300x2_20260608_final/buffered_mt_segments.csv` | MT context segments sau buffer |

## 10. Bước tiếp theo

1. Manual review 50 mẫu English và 50 mẫu Vietnamese từ `buffered_mt_segments.csv`.
2. Gắn nhãn từng output: `complete`, `cut`, `over_merged`, `too_short`, `too_long`.
3. Tune tiếp weak-ending dictionary theo lỗi thật.
4. Nếu cần latency thấp hơn, benchmark thêm config `maxContextMs=8000` và so sánh với config hiện tại.
5. Sau khi teammate MT tích hợp, đo thêm translation quality before/after trên cùng MT input set.

## 11. Phạm vi sau khi thêm VI-ZH/ZH-VI

Benchmark MT context buffer hiện tại chỉ đo trên dữ liệu EN/VI đã có transcript ASR và MT signal. Khi thêm flow VI-ZH và ZH-VI cho `asr-main`, kết quả benchmark EN/VI không được tự động suy ra cho tiếng Trung.

> Cập nhật 2026-06-18: sau `9ce16de`, `main` đã nhận kiến trúc live interpreter
> từ `multi-opus`. Vì vậy `asr-main` trong đoạn này là ngữ cảnh lịch sử; các
> benchmark VI-ZH/ZH-VI tiếp theo nên chạy trên `main`/`multi-opus` hiện tại.

Quy ước đánh giá:

- EN/VI: tiếp tục dùng số liệu hiện tại cho buffer ngữ cảnh.
- VI-ZH/ZH-VI placeholder: chỉ dùng để kiểm tra wiring UI/pipeline/TTS, không dùng để kết luận chất lượng dịch.
- VI-ZH/ZH-VI model thật: cần benchmark riêng với số mẫu thật, tách metric ASR, MT, TTS, TTFA và tỷ lệ câu cụt trước MT.
