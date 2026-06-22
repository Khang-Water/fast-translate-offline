# Báo cáo benchmark ASR streaming - 08/06/2026

## 1. Mục tiêu kiểm chứng

Benchmark này trả lời 4 câu hỏi chính:

1. ASR streaming on-device có chạy được khi không có mạng không?
2. Chất lượng hiện tại của Vietnamese và English khác nhau thế nào?
3. Vấn đề chính đang nằm ở runtime/latency hay chất lượng model?
4. Cần làm gì tiếp theo trước khi gọi ASR là production-ready?

Kết luận ngắn từ số liệu:

- Streaming ASR đã chạy được trên 600 mẫu audio thật.
- Vietnamese tốt hơn English rõ rệt: VI blank 0/300, EN blank 46/300.
- Latency/RTF không phải blocker: avg inference RTF toàn bộ là 0.1148, nhanh hơn real-time khoảng 8.7 lần.
- Blocker chính là chất lượng English theo domain, đặc biệt multilingual / dirty / out-of-domain speech.

## 2. Phạm vi benchmark

| Hạng mục | Giá trị |
|---|---|
| Tổng số mẫu | 600 audio thật |
| English | 300 mẫu |
| Vietnamese | 300 mẫu |
| Cách xử lý audio | Streaming chunks 100 ms |
| Điều kiện mạng | Network tắt trước khi chạy |
| Metrics ghi nhận | Transcript, WER, CER, latency, RTF, final events, RAM, blank/non-blank |

### Các chỉ số chính

| Chỉ số | Ý nghĩa |
|---|---|
| WER | Word Error Rate, càng thấp càng tốt |
| CER | Character Error Rate, càng thấp càng tốt |
| Blank transcript | Audio chạy xong nhưng ASR không trả ra chữ nào |
| Wall RTF | Tốc độ tổng thể tính theo thời gian chạy thực tế |
| Inference RTF | Tốc độ riêng phần inference; nhỏ hơn 1.0 nghĩa là nhanh hơn real-time |
| First event latency | Thời gian đến khi ASR trả kết quả đầu tiên |

## 3. Scorecard tổng quan

| Split | Rows | Blank | Avg WER | Median WER | Avg CER | Median CER | Wall RTF | Inference RTF | Wall ms | First event ms | Final events | RAM MB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ALL | 600 | 46/600 (7.7%) | 0.3341 | 0.2500 | 0.2912 | 0.2019 | 0.1255 | 0.1148 | 1157.5 | 219.3 | 2.0817 | 263.6 |
| EN | 300 | 46/300 (15.3%) | 0.4549 | 0.4000 | 0.3913 | 0.3101 | 0.1375 | 0.1259 | 990.1 | 192.7 | 1.5133 | 195.0 |
| VI | 300 | 0/300 (0.0%) | 0.2134 | 0.1806 | 0.1911 | 0.1590 | 0.1135 | 0.1036 | 1324.9 | 241.7 | 2.6500 | 332.1 |

Cách đọc:

- Hệ thống xử lý đủ nhanh: inference RTF toàn bộ là 0.1148, nhanh hơn real-time khoảng 8.7 lần.
- VI là phần mạnh nhất: 0 blank transcript, WER/CER thấp hơn EN.
- EN không chậm, nhưng chất lượng chưa ổn định: 46 blank transcripts và WER cao hơn VI đáng kể.

## 4. So sánh EN và VI

| Chỉ số | English | Vietnamese | Nhận định |
|---|---:|---:|---|
| Rows | 300 | 300 | Cùng số lượng mẫu |
| Blank transcript | 46/300 (15.3%) | 0/300 (0.0%) | VI tốt hơn rõ rệt |
| Avg WER | 0.4549 | 0.2134 | VI thấp hơn |
| Median WER | 0.4000 | 0.1806 | VI ổn định hơn |
| Avg CER | 0.3913 | 0.1911 | VI thấp hơn |
| Avg inference RTF | 0.1259 | 0.1036 | Cả hai đều nhanh hơn real-time |

Kết luận so sánh:

- VI tốt hơn EN về cả blank transcript, WER và CER.
- Cả hai đều đủ nhanh về runtime.
- Vì vậy blocker không phải tốc độ, mà là chất lượng EN.

## 5. Breakdown English theo domain

English không hỏng đều trên mọi loại audio. Kết quả chia thành nhóm mạnh và nhóm rủi ro.

| EN domain | Rows | Blank | Avg WER | Median WER | Avg CER | Median CER | Inference RTF | Đánh giá |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| Read speech clean | 50 | 0/50 (0.0%) | 0.0709 | 0.0532 | 0.0533 | 0.0451 | 0.1270 | Tốt |
| Read speech harder | 50 | 0/50 (0.0%) | 0.0997 | 0.1010 | 0.0740 | 0.0608 | 0.1269 | Tốt |
| Diverse web clean | 50 | 1/50 (2.0%) | 0.5441 | 0.5000 | 0.4197 | 0.3623 | 0.1351 | Yếu dù blank thấp |
| Diverse web dirty train | 50 | 0/50 (0.0%) | 0.4887 | 0.4484 | 0.3939 | 0.3504 | 0.1134 | Yếu, transcript có nhưng sai nhiều |
| Diverse web dirty validation | 50 | 11/50 (22.0%) | 0.7380 | 0.8333 | 0.6456 | 0.7573 | 0.1341 | Rủi ro cao |
| Multilingual clean validation | 50 | 34/50 (68.0%) | 0.7879 | 1.0000 | 0.7616 | 1.0000 | 0.1191 | Rủi ro rất cao |

Kết luận từ breakdown:

- English không phải hỏng runtime toàn cục.
- Read-speech tốt, nhưng multilingual / dirty / out-of-domain speech yếu rõ rệt.
- Multilingual clean validation chiếm 34/46 blank transcripts của English, tương đương khoảng 73.9% tổng blank của English.

## 6. Vietnamese domain result

| Domain | Rows | Blank | Avg WER | Median WER | Avg CER | Median CER | Inference RTF | Đánh giá |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| Multilingual clean validation | 300 | 0/300 (0.0%) | 0.2134 | 0.1806 | 0.1911 | 0.1590 | 0.1036 | Mạnh hơn EN baseline |

Ý nghĩa:

- Cùng nhóm multilingual validation, Vietnamese không gặp blank transcript.
- Đây là lý do VI được đánh giá mạnh hơn EN ở baseline hiện tại.

## 7. Worst-case evidence

| Quan sát | Số liệu / bằng chứng | Ý nghĩa |
|---|---|---|
| Worst samples | Top worst samples đều thuộc English | Rủi ro chính nằm ở EN |
| WER cao nhất | Có sample English WER lên tới 1.2414 | Sai nặng, không chỉ sai nhẹ |
| Nhiều WER = 1.0000 | Nhiều sample English nhận sai gần như toàn bộ theo word-level | Không nên claim EN production-quality tổng quát |
| Blank/short transcript | Một số worst-case có transcript rất ngắn hoặc blank trong khi reference có nội dung rõ | Cần model/domain A/B test |

## 8. Tác động của thay đổi gần đây

Một thay đổi đã được thêm vào bước kết thúc session streaming: thêm 800 ms trailing silence trước khi finalize.

| Chỉ số English | Trước thay đổi | Sau thay đổi | Cải thiện |
|---|---:|---:|---|
| Blank transcripts | 54/300 (18.0%) | 46/300 (15.3%) | Giảm 8 sample, giảm khoảng 14.8% theo số blank |
| Avg WER | 0.4830 | 0.4549 | Giảm 0.0281, khoảng 5.8% relative |
| Network dependency | Không | Không | Giữ no-network |
| Offline fallback | Không dùng | Không dùng | Giữ streaming-only |

Đánh giá:

- Thay đổi này có tác dụng thật.
- Nó giúp một số utterance ngắn/cụt đuôi finalize tốt hơn.
- Nhưng mức cải thiện chưa đủ để giải quyết chất lượng English tổng thể.
- Phần còn lại nên xử lý bằng model/domain A/B test, không chỉ tiếp tục tuning finalization.

## 9. Kiểm chứng production surface

| Kiểm chứng | Kết quả | Ý nghĩa |
|---|---|---|
| Streaming ASR khi tắt network | Pass | Đúng hướng no-network |
| Smoke test trên thiết bị/emulator | Pass trong điều kiện no-network | Đường runtime chạy được |
| Unit tests | Pass | Logic nền ổn |
| Debug build | Pass | App build được với cấu hình hiện tại |
| Production ASR path | Chỉ giữ đường streaming | Không dựa vào offline fallback |
| Guard test | Có | Giảm rủi ro đưa lại offline ASR hoặc network dependency |

Ý nghĩa:

- Kiến trúc production đang đi đúng hướng: on-device, streaming-only, no-network.
- Rủi ro còn lại không nằm ở việc gọi nhầm network/offline fallback, mà nằm ở chất lượng model English.

## 10. Kết luận quyết định

| Nhóm claim | Có thể nói / chưa nên nói | Lý do |
|---|---|---|
| Có thể claim | ASR streaming on-device đã được tích hợp | Benchmark chạy trên 600 mẫu audio thật |
| Có thể claim | Vietnamese đang là production candidate tốt hơn | VI blank 0/300, Avg WER 0.2134 |
| Có thể claim | Runtime đủ nhanh cho hướng real-time | Inference RTF toàn bộ 0.1148 |
| Có thể claim | Kiến trúc no-network / streaming-only đã được guard | Production surface checks pass |
| Chưa nên claim | English production-quality tổng quát | EN blank 46/300, Avg WER 0.4549 |
| Chưa nên claim | ASR hoàn toàn production-ready cho cả EN và VI | EN còn rủi ro domain rõ rệt |
| Chưa nên claim | Kết quả read-speech đại diện cho toàn bộ English | Read-speech tốt nhưng multilingual/dirty yếu |

## 11. Hướng tiếp theo và decision gate

| Hướng tiếp theo | Mục tiêu |
|---|---|
| Thêm model English streaming local khác | A/B test chất lượng EN |
| Chạy lại cùng benchmark 300 EN + 300 VI | So sánh công bằng với baseline hiện tại |
| So sánh English blank rate, WER, CER, domain breakdown | Xác định model mới có giảm đúng blocker không |
| Đảm bảo Vietnamese không regression | Không đánh đổi chất lượng VI |
| Giữ điều kiện no-network | Bảo toàn production constraint |

| Decision gate | Điều kiện cần |
|---|---|
| Vietnamese | Tiếp tục giữ 0 blank transcript hoặc giải thích rõ regression nếu có |
| English | Giảm đáng kể blank transcripts và WER ở out-of-domain speech |
| Runtime | Inference RTF tiếp tục nhỏ hơn 1.0 trên thiết bị mục tiêu |
| Architecture | Giữ on-device, no-network, streaming-only |
