# PiperTTS Selection Report

Generated: 2026-06-03

## 1. Tóm tắt codebase

- Workspace hiện là một codebase benchmark TTS khá hoàn chỉnh, đã cover:
  - Viability check repo/model/license.
  - Benchmark hiệu năng local.
  - Full Vietnamese test set 90 câu.
  - Audio artifact check.
  - Automotive/noise sample generation.
  - Distillation/optimization feasibility.
- Các model/repo chính đã được kéo và pin commit:
  - `Piper` `v1.4.2` commit `2a60c2bd152356b613673ecaa0e15cbd3c0e502c`
  - `Supertonic` `v3.0.0` commit `dff55dc00064c398736080c78195f577527832ae`
  - `VieNeu-TTS` `v2.7.0` commit `2922853e12aa3294f65f59d83c8c44fc1beb8778`
  - `MeloTTS_Vietnamese` commit `235871bcec5450c3bbc179c2247cd2b243a43897`
- Quy mô dữ liệu đã ghi nhận trong repo:
  - `10,665+` files
  - `17` report tài liệu
  - `349` file WAV
  - `190` benchmark/full-test runs
  - `90` test cases, `88` success, `2` failed do empty-input

## 2. Điểm mấu chốt của toàn bộ benchmark

Kết luận phụ thuộc hoàn toàn vào cách chạy Piper:

1. `Piper CLI`:
   - Mỗi request gánh cả startup + model load + synth + WAV write.
   - Không đại diện cho production service.
2. `Piper Python API / resident process`:
   - Load model một lần, giữ model trong RAM.
   - Đây mới là mode đúng cho embedded/offline/automotive.

Nếu benchmark theo `CLI`, Piper trông chậm.
Nếu benchmark theo `resident API`, Piper là model đạt target triển khai rõ ràng nhất trong repo này.

## 3. Số liệu benchmark cốt lõi

### 3.1 So sánh benchmark cũ giữa 3 model

Nguồn: `reports/performance_benchmark_results.md`, `artifacts/performance/summary_all.csv`

| Model | Mode | Runs | Mean latency | p95 | Mean RTF | Peak RAM |
|---|---|---:|---:|---:|---:|---:|
| Piper `vi_VN-vais1000-medium` | CLI | 25 | `2408.65 ms` | `3619.89 ms` | `2.096` | `160.57 MB` |
| Supertonic 3 | Python API | 25 | `1175.37 ms` | `1496.65 ms` | `0.482` | `488.95 MB` |
| VieNeu-TTS turbo | Python API | 25 | `1390.97 ms` | `1588.11 ms` | `0.778` | `899.36 MB` |

Nhìn theo bảng này, Supertonic thắng về latency. Nhưng đây là so sánh không công bằng vì Piper đang bị đo ở `CLI-mode`.

### 3.2 Benchmark đúng mode production của Piper

Nguồn: `artifacts/performance_python_api/results.json`

Piper `vi_VN-vais1000-medium` khi chạy `Python API`:

- Warmup runs: `2`
- Measured runs: `25`
- Model load time: `1.218 s`
- Mean latency: `57.69 ms`
- Median latency: `54.83 ms`
- Std latency: `10.69 ms`
- Min latency: `51.57 ms`
- Max latency: `107.44 ms`
- Mean RTF: `0.0504`
- Median RTF: `0.0485`
- RTF stdev: `0.00848`

Diễn giải:

- Nhanh hơn `Supertonic` khoảng `20.4x` theo mean latency (`1175.37 / 57.69`).
- Nhanh hơn `VieNeu Turbo` khoảng `24.1x` (`1390.97 / 57.69`).
- Nhanh hơn chính `Piper CLI` khoảng `41.8x` (`2408.65 / 57.69`).

## 4. Full Vietnamese test set

Nguồn: `artifacts/full_test_set/full_test_results.json`

Piper `Python API` đã chạy trên full set `90` case:

- Total cases: `90`
- Successful: `88`
- Failed: `2`
- Failure type: cả `2` case đều là empty-input, lỗi `float division by zero`
- Mean latency toàn bộ tập: `137.68 ms`
- Median latency: `103.21 ms`
- Std latency: `114.07 ms`
- Min latency: `22.45 ms`
- Max latency: `874.31 ms`
- Mean RTF: `0.07298`
- Model load time: `3.239 s`

### Theo lớp latency automotive

| Class | Target | Count | Mean latency | Median | Kết quả |
|---|---:|---:|---:|---:|---|
| A Alert | `<150 ms` | 15 | `59.90 ms` | `60.84 ms` | PASS |
| B Navigation | `<300 ms` | 62 | `115.77 ms` | `107.40 ms` | PASS |
| C Information | `<500 ms` | 11 | `367.23 ms` | `344.63 ms` | PASS |

### Theo nhóm nội dung

| Category | Count | Mean latency | Median |
|---|---:|---:|---:|
| A plain Vietnamese | 18 | `176.38 ms` | `158.65 ms` |
| B automotive navigation | 14 | `91.95 ms` | `86.07 ms` |
| C symbolic / un-normalized | 24 | `151.28 ms` | `130.70 ms` |
| D ambiguity / tone | 12 | `82.31 ms` | `79.46 ms` |
| E code-switching VI-EN | 10 | `150.53 ms` | `104.54 ms` |
| F stress / stability | 10 | `152.97 ms` | `84.69 ms` |

Nhận xét:

- Với workload thực tế hơn 1 câu benchmark đơn, Piper vẫn pass đủ 3 ngưỡng automotive.
- Điểm yếu rõ nhất hiện tại không phải tốc độ mà là `empty-input handling`.

## 5. Lý do chọn PiperTTS

### 5.1 Hiệu năng production tốt nhất trong codebase này

- `57.69 ms` mean latency ở warm resident API là con số mạnh nhất hiện có cho triển khai local.
- `RTF 0.0504` nghĩa là nhanh hơn real-time khoảng `19.8x`.
- `159 MB` peak RAM ở benchmark cũ vẫn là footprint thấp nhất trong 3 model chính.

### 5.2 Fit tốt nhất cho edge/offline/automotive

- Model Vietnamese ONNX gọn: `60.3 MB`.
- Không cần GPU.
- Có `Python API`, `HTTP server`, `C/C++`, `Docker`.
- Có support stream/raw chunk ở mức runtime path của Piper.

### 5.3 Maturity triển khai tốt

- Repo benchmarkable, docs/train/export đầy đủ.
- Có nhiều biến thể voice:
  - `vi_VN-vais1000-medium`: `60.3 MB`, `22050 Hz`, license `CC BY 4.0`
  - `vi_VN-25hours_single-low`: `60.2 MB`, `16000 Hz`, license `Unknown`
  - `vi_VN-vivos-x_low`: `26.5 MB`, `16000 Hz`, `65` speakers, `CC BY-NC-SA 4.0`

### 5.4 So với các lựa chọn khác

- `Supertonic`: nhanh ở benchmark cũ nhưng RAM cao hơn `3.0x`, license weights `OpenRAIL`, Vietnamese chỉ là một phần trong multilingual stack.
- `VieNeu-TTS turbo`: RAM cao hơn `5.6x`, model lớn hơn nhiều (`766.0 MB` download cho v2), benchmark warm API vẫn chậm hơn rõ rệt.
- `MeloTTS Vietnamese`: benchmark CPU chậm hơn Piper khoảng `39.9x` trong report so sánh đã có.

## 6. Rủi ro và khoảng trống còn lại

Chưa nên gọi là kết luận audio-quality cuối cùng vì các phần sau vẫn còn thiếu hoặc mới ở mức methodology:

- Chưa có ASR WER/CER hoàn chỉnh cho toàn bộ model family.
- Chưa có manual listening/MOS hoàn chỉnh cho `349` WAV.
- Chưa có edge hardware benchmark ngoài máy hiện tại.
- Chưa có benchmark server/streaming/first-audio-latency riêng.
- Có `2/90` case lỗi với input rỗng hoặc toàn khoảng trắng.

Audio/artifact check hiện có cho smoke/noisy samples không cho thấy lỗi clipping:

- `clipping_ratio = 0.0` trên các noisy sample đã lưu.
- Không có `repeated_segment_count`.
- Không có `empty_output` trên các sample noisy hợp lệ.

## 7. Kết luận chọn model

### Quyết định

Chọn `piperTTS`, cụ thể ưu tiên:

`Piper vi_VN-vais1000-medium` chạy ở `Python API / resident process`.

### Lý do chốt

- Đây là model duy nhất trong codebase hiện có bằng chứng định lượng rằng:
  - Pass `Class A <150 ms`
  - Pass `Class B <300 ms`
  - Pass `Class C <500 ms`
- Có latency production-grade tốt nhất khi benchmark đúng mode triển khai:
  - `57.69 ms` mean trên 25 run warm API
  - `137.68 ms` mean trên full set 90 case
- Có footprint nhỏ nhất trong nhóm model chính:
  - `60.3 MB` model disk
  - `159 MB` peak RAM

### Khuyến nghị triển khai

Không dùng `Piper CLI` cho production benchmark hay serving.

Nên triển khai theo một trong 3 cách:

1. `Python API` giữ model resident trong process.
2. `piper.http_server` nếu cần service nội bộ.
3. `C/C++/ONNX Runtime` nếu cần nhúng sâu vào embedded stack.

### Việc cần làm ngay trước production

1. Chặn `empty string / whitespace-only input` ở layer ứng dụng.
2. Chạy ASR + manual listening trên tập `349` WAV.
3. Đo thêm `first-audio latency` ở chế độ streaming/server.
4. Re-benchmark trên đúng phần cứng edge mục tiêu.
