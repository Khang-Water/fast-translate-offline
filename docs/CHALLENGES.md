# Engineering Challenges

Nhật ký các vấn đề kỹ thuật khó, nguyên nhân gốc, và cách vượt qua. Mỗi mục là một
"chiến dịch" debug để team sau khỏi đi lại từ đầu.

---

## #1 — Hai ONNX Runtime trong cùng 1 APK (sherpa-onnx + onnxruntime-android)

**Ngày:** 2026-06-03 · **Liên quan:** wire MT (OPUS-MT) vào branch UI · **PR fix:** #16

### TL;DR

ASR/TTS chạy bằng **sherpa-onnx**, MT (OPUS-MT) chạy bằng **onnxruntime-android** chính
chủ. Cả hai cùng đóng gói một file native tên `libonnxruntime.so`. Android chỉ giữ **1**
`lib/<abi>/libonnxruntime.so` trong APK, mà hai bản build này export `OrtGetApiBase` với
**symbol-versioning khác nhau** → JNI nào không phải chủ của bản `.so` còn lại sẽ crash:

```
java.lang.UnsatisfiedLinkError: dlopen failed:
  cannot locate symbol "OrtGetApiBase" referenced by "libonnxruntime4j_jni.so"
```

**Cách vượt qua:** đổi tên runtime của sherpa thành `libort_sherpa.so` (sửa luôn
`DT_SONAME` + `DT_NEEDED` trong mọi `.so` của sherpa) để hai runtime sống chung. Patch
in-place, giữ nguyên độ dài chuỗi → không cần parse ELF. Tự động hoá bằng
`scripts/patch-sherpa-onnxruntime.java`, gọi trong `scripts/setup-libs.sh`.

### Bối cảnh

Pipeline là **ASR → MT → TTS** (xem `PipelineOrchestrator`). UI đã có sẵn slot MT
(`Translator`), trước đó dùng `StubTranslator`. Khi thay bằng `OnnxTranslator` thật
(OPUS-MT qua ONNX Runtime), app build OK nhưng **bấm mic là chết** ở bước MT.

### Triệu chứng

Bước ASR + TTS chạy, tới `OnnxTranslator.ensureLoaded()` thì:

```
E/MainActivity: java.lang.NoClassDefFoundError: ai.onnxruntime.OrtSession$SessionOptions
  ...
Caused by: java.lang.UnsatisfiedLinkError: dlopen failed:
  cannot locate symbol "OrtGetApiBase" referenced by "libonnxruntime4j_jni.so"
    at ai.onnxruntime.OnnxRuntime.load(OnnxRuntime.java:331)
```

`UnsatisfiedLinkError`/`NoClassDefFoundError` là `Error` (không phải `Exception`) nên
`try/catch (Exception)` trong `translate()` **không bắt được** → văng lên trên.

### Nguyên nhân gốc

Hai stack mỗi bên kèm một `libonnxruntime.so` riêng:

| Stack | Dùng cho | JNI | Cần `libonnxruntime.so` của |
|---|---|---|---|
| sherpa-onnx 1.13.2 (AAR) | ASR (Whisper) + TTS (Piper) | `libsherpa-onnx-jni.so` | bản build của **k2-fsa** |
| onnxruntime-android (Maven) | MT (OPUS-MT) | `libonnxruntime4j_jni.so` | bản build của **Microsoft** |

APK chỉ chứa **1** `lib/<abi>/libonnxruntime.so` (cùng tên → Gradle `pickFirst` bỏ bớt 1).
Mấu chốt: **k2-fsa build onnxruntime kèm version-script (symbol có version tag), còn
Microsoft build export symbol không version.** Một JNI biên dịch theo kiểu này không
link được `.so` kiểu kia → **loại trừ lẫn nhau**. Đây KHÔNG phải lỗi version number —
không có version `onnxruntime-android` nào trên Maven sửa được.

> Vì sao trước đây không thấy? Branch MT gốc **tắt** sherpa AAR và dùng ASR/TTS stub →
> trong APK chỉ có 1 onnxruntime → không đụng. Lỗi chỉ lộ khi **ASR/TTS thật (sherpa) +
> MT thật** cùng nằm trong 1 APK.

### Hành trình debug (các cách đã thử & vì sao trượt)

| # | Thử | Kết quả |
|---|---|---|
| 1 | Đảo thứ tự khai báo dependency để `pickFirst` giữ bản official | ❌ AGP không theo thứ tự khai báo; vẫn giữ `.so` của sherpa → MT crash |
| 2 | Strip hẳn `libonnxruntime.so` của sherpa, ép dùng bản official cho cả hai | ❌ Đảo lỗi: **sherpa JNI** crash `OrtGetApiBase` trên bản official |
| 3 | Pin `onnxruntime-android` = đúng version sherpa bundle (1.20.x) | ❌ Vẫn lệch symbol-version giữa build k2-fsa và Microsoft → 1 trong 2 JNI crash |
| 4 | **Đổi SONAME của sherpa runtime** → `libort_sherpa.so` | ✅ Hai runtime sống chung, không đụng tên |

Kết luận sau (1)(2)(3): hai bản build **không thể** dùng chung 1 `libonnxruntime.so`.
Phải cho mỗi bên một file native tên khác nhau.

### Cách vượt qua (giải pháp)

Trong mỗi `.so` của sherpa, chuỗi `libonnxruntime.so` chỉ xuất hiện **đúng 1 lần**
(chính là entry `DT_SONAME` / `DT_NEEDED`). Tên mới `libort_sherpa.so` (16 ký tự) **ngắn
hơn** tên cũ (17 ký tự) → ghi đè tại chỗ + đệm null, **không đổi offset** → không cần
parse cấu trúc ELF, đúng cho cả 4 ABI (32-bit lẫn 64-bit).

`scripts/patch-sherpa-onnxruntime.java` (single-file Java, idempotent):

1. Mở AAR (zip).
2. Với mọi `.so`: thay 18 byte `libonnxruntime.so\0` → `libort_sherpa.so\0\0` (cùng độ dài).
3. Đổi tên các entry `jni/<abi>/libonnxruntime.so` → `jni/<abi>/libort_sherpa.so`.
4. Nếu AAR đã có `libort_sherpa.so` → bỏ qua (chạy lại an toàn).

Kết quả: official giữ `libonnxruntime.so` (cho `libonnxruntime4j_jni.so` của MT), sherpa
dùng `libort_sherpa.so` (cho `libsherpa-onnx-jni.so` của ASR/TTS). Hết đụng `pickFirst`.

`scripts/setup-libs.sh` gọi patcher ngay sau khi tải AAR (cần JDK — vốn đã có để build
Android):

```bash
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
"$JAVA_BIN" "$ROOT_DIR/scripts/patch-sherpa-onnxruntime.java" "$LIBS_DIR/$SHERPA_AAR"
```

> ⚠️ Ai đã tải AAR **trước** thay đổi này phải chạy lại `setup-libs.sh` để patch, nếu
> không MT vẫn crash.

### Vì sao không gộp về 1 runtime?

- Cho MT chạy trên runtime của sherpa: sherpa **không** expose API chạy ONNX session
  tổng quát trong Java (chỉ ASR/TTS/VAD…). Không khả thi.
- Cho ASR/TTS chạy trên onnxruntime official: phải **viết lại** toàn bộ Whisper + Piper
  (feature extraction, espeak-ng, vocoder…) — sherpa là cả một framework, không chỉ là
  wrapper runtime. Quá tốn kém.

→ Hai runtime cùng tồn tại (khác tên) là cách thực dụng, ổn định, ít rủi ro nhất.

### Bài học

- `.so` trùng tên giữa các dependency là bom hẹn giờ — `pickFirst` "thành công khi build"
  rồi **crash lúc runtime**.
- ONNX Runtime: C++ API là header-only wrap trên **C API** (ổn định). Nhưng symbol
  **versioning** của bản build mới là thứ quyết định link được hay không, không phải số version.
- Patch ELF mức "đổi chuỗi cùng độ dài" rất rẻ và an toàn — không cần `patchelf`/NDK khi
  tên mới ngắn hơn hoặc bằng tên cũ.

### Liên quan (cùng ngày): MT dịch sai vì CHỮ HOA

Sau khi hết crash, VI→EN ra rác (`NHỮNG NƠI…` → `THE DIFFERENT DIFFERENT`). Vì ASR tiếng
Việt (zipformer) trả **TOÀN CHỮ HOA**, còn vocab SentencePiece của OPUS-MT là **chữ
thường** → token thành `<unk>`. Fix: `OnnxTranslator` hạ chữ thường khi input toàn hoa
(không đụng text mixed-case của Whisper EN). Cùng câu đó → "Where the disease is contained".

### Tham chiếu

- `scripts/patch-sherpa-onnxruntime.java`, `scripts/setup-libs.sh`
- `app/src/main/java/com/example/translationapp/engine/OnnxTranslator.kt`
- `app/build.gradle.kts` (`packaging.jniLibs.pickFirsts`, `noCompress`)
- PR #16 (fix), PR #15 (wire MT — merged)
