Bạn có thể viết lại theo dạng tài liệu kỹ thuật ngắn gọn như sau:

### Dynamic Batching

* Sử dụng chế độ **`transducer_dynamic`**.
* Chính sách gom batch: **`all_buckets`**.
* Chia audio theo các bucket thời lượng:

  * 0–5 giây
  * 5–15 giây
  * 15–60 giây

### Mixed Queue (Audio ngắn và dài)

* Cho phép trộn audio ngắn và dài trong cùng hàng đợi.
* Sử dụng **padding** kết hợp trường **`AUDIO_LENGTH`** để gom batch, ngay cả khi kích thước đầu vào khác nhau.

### SLA và Tiêu chí lựa chọn

* Mục tiêu:

  * Short audio: **P95 ≤ 1000 ms**
  * Long audio: **Latency ≤ 3000 ms**
  * **RTF ≤ 1.0**
* Cấu hình được chọn dựa trên cờ **`recommended`** từ kết quả benchmark.

### Kết quả Benchmark

* Với chính sách **`all_buckets`**:

  * **Batch capacity = 8** → Đạt yêu cầu SLA (**recommended**).
  * **Batch capacity = 4** → Không đạt SLA do **P95 vượt ngưỡng cho phép**.

### Xử lý Audio Dài (Offline)

* Mặc định chia audio thành các đoạn cố định **15 giây**.
* **Không sử dụng overlap** giữa các đoạn.

### Chia Đoạn Theo Khoảng Lặng

* Đã benchmark phương án chia theo **silence boundary**.
* Kết quả không tốt hơn phương án chia cố định **15 giây**.
* Do đó tiếp tục sử dụng **fixed chunking 15s** làm cấu hình mặc định.
