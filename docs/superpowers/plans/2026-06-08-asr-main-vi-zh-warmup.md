# ASR Main VI-ZH/ZH-VI And TTS Warm-Up Implementation Plan

> **Historical note updated 2026-06-18:** this plan predates `9ce16de`
> (`Merge multi-opus into main`). It records the old implementation strategy for
> moving streaming ASR work from `asr-main` toward the app baseline. Current
> `main` already contains the multi-opus live interpreter architecture, including
> streaming ASR, semantic turns, VI<->ZH pivot translation, AEC/playback gating,
> low-memory ONNX session options, and live hotswap from `3399e0e`. Do not run
> this plan as a current task list without first revalidating it against `main`.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nang cap nhanh `asr-main` de giu streaming ASR lam loi, dong thoi lay cac phan non-ASR tot hon tu `main`: flow VI-ZH/ZH-VI, chon source/target ro rang, placeholder MT/ASR an toan, va TTS warm-up co kiem soat.

**Architecture:** `asr-main` van phai bat dau tu streaming ASR va goi MT/TTS qua `runFromAsr(...)`. Thay vi quay lai pipeline raw PCM cua `main`, ta them `SupportedFlow` vao engine layer, de `MainActivity` chon `flow`, roi truyen `flow.src/flow.tgt` vao streaming ASR va `PipelineOrchestrator.runFromAsr(asrResult, flow)`. TTS warm-up duoc bat lai theo cach co guard de khong lam crash startup khi native TTS/model loi.

**Tech Stack:** Android/Kotlin, Sherpa ONNX ASR/TTS, ONNX Runtime MT, JUnit unit tests, Gradle.

---

## Nguyen tac khong duoc pha

- Khong thay doi ban chat runtime ASR cua `asr-main`: van la offline streaming ASR, phat sinh partial/final/MT signal, va dung `MtContextBuffer` truoc MT.
- Khong merge wholesale tu `main`; chi port nhung phan non-ASR tot hon.
- VI-ZH/ZH-VI co the dung placeholder MT/ASR nhu `main` neu model MT/ASR that chua co. Phai hien thi ro trong log/test de khong bi hieu nham la model that.
- Warm-up TTS khong duoc lam app crash o `onCreate`.
- Moi thay doi phai co unit test hoac verification build.

## File map

- Modify: `app/src/main/java/com/example/translationapp/engine/Engines.kt`
  - Them `Lang.ZH`.
  - Them `SupportedFlow` voi `EN_TO_VI`, `VI_TO_EN`, `VI_TO_ZH`, `ZH_TO_VI`.
- Modify: `app/src/main/java/com/example/translationapp/pipeline/PipelineOrchestrator.kt`
  - Giu `runFromAsr(...)`.
  - Doi contract tu `src: Lang` sang `flow: SupportedFlow`.
  - Them placeholder MT cho VI-ZH/ZH-VI.
  - Neu ZH-VI can placeholder ASR, xu ly bang `AsrResult` placeholder khi flow yeu cau, nhung khong pha streaming ASR cho EN/VI.
- Modify: `app/src/main/java/com/example/translationapp/ui/MainActivity.kt`
  - Doi `srcLang` thanh `flow`.
  - Lay lai source picker/target picker/swap cua `main`.
  - Giu `StreamingAsrSession`, `MtContextBuffer`, va handoff `runFromAsr(...)`.
  - Them warm-up TTS co guard.
- Modify: `app/src/test/java/com/example/translationapp/pipeline/PipelineOrchestratorTest.kt`
  - Cap nhat test theo `SupportedFlow`.
  - Them test placeholder VI-ZH/ZH-VI.
- Modify/Create: `app/src/test/java/com/example/translationapp/ui/MainActivityFlowPolicyTest.kt`
  - Neu co the test logic tach rieng; neu MainActivity kho test, tach helper flow policy vao file nho.
- Modify: `docs/mt_context_buffer_benchmark_report_vi.md`
  - Them ghi chu scope: benchmark hien tai danh gia EN/VI; VI-ZH/ZH-VI la flow moi can benchmark rieng sau khi co model/output that.

---

### Task 1: Them `SupportedFlow` vao engine layer

**Files:**
- Modify: `app/src/main/java/com/example/translationapp/engine/Engines.kt`
- Test: `app/src/test/java/com/example/translationapp/engine/SupportedFlowTest.kt`

- [ ] **Step 1: Viet failing test cho flow matrix**

Tao file `app/src/test/java/com/example/translationapp/engine/SupportedFlowTest.kt`:

```kotlin
package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportedFlowTest {
    @Test
    fun `supported flow has expected directions`() {
        assertEquals(SupportedFlow.EN_TO_VI, SupportedFlow.from(Lang.EN, Lang.VI))
        assertEquals(SupportedFlow.VI_TO_EN, SupportedFlow.from(Lang.VI, Lang.EN))
        assertEquals(SupportedFlow.VI_TO_ZH, SupportedFlow.from(Lang.VI, Lang.ZH))
        assertEquals(SupportedFlow.ZH_TO_VI, SupportedFlow.from(Lang.ZH, Lang.VI))
        assertNull(SupportedFlow.from(Lang.EN, Lang.ZH))
    }

    @Test
    fun `target list follows supported flows`() {
        assertEquals(listOf(Lang.VI), SupportedFlow.targetsFor(Lang.EN))
        assertEquals(listOf(Lang.EN, Lang.ZH), SupportedFlow.targetsFor(Lang.VI))
        assertEquals(listOf(Lang.VI), SupportedFlow.targetsFor(Lang.ZH))
    }

    @Test
    fun `placeholder flags are explicit`() {
        assertFalse(SupportedFlow.EN_TO_VI.usesPlaceholderAsr)
        assertFalse(SupportedFlow.EN_TO_VI.usesPlaceholderMt)
        assertFalse(SupportedFlow.VI_TO_EN.usesPlaceholderAsr)
        assertFalse(SupportedFlow.VI_TO_EN.usesPlaceholderMt)
        assertFalse(SupportedFlow.VI_TO_ZH.usesPlaceholderAsr)
        assertTrue(SupportedFlow.VI_TO_ZH.usesPlaceholderMt)
        assertTrue(SupportedFlow.ZH_TO_VI.usesPlaceholderAsr)
        assertTrue(SupportedFlow.ZH_TO_VI.usesPlaceholderMt)
    }
}
```

- [ ] **Step 2: Run test de thay fail**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.translationapp.engine.SupportedFlowTest"
```

Expected: FAIL vi `Lang.ZH` hoac `SupportedFlow` chua ton tai tren `asr-main`.

- [ ] **Step 3: Them implementation toi thieu**

Sua `app/src/main/java/com/example/translationapp/engine/Engines.kt`:

```kotlin
enum class Lang { EN, VI, ZH }

enum class SupportedFlow(
    val src: Lang,
    val tgt: Lang,
    val usesPlaceholderAsr: Boolean,
    val usesPlaceholderMt: Boolean,
) {
    EN_TO_VI(Lang.EN, Lang.VI, false, false),
    VI_TO_EN(Lang.VI, Lang.EN, false, false),
    VI_TO_ZH(Lang.VI, Lang.ZH, false, true),
    ZH_TO_VI(Lang.ZH, Lang.VI, true, true);

    fun reversed(): SupportedFlow = requireNotNull(from(tgt, src)) {
        "No reverse flow for $this"
    }

    companion object {
        fun from(src: Lang, tgt: Lang): SupportedFlow? =
            entries.firstOrNull { it.src == src && it.tgt == tgt }

        fun targetsFor(src: Lang): List<Lang> =
            entries.filter { it.src == src }.map { it.tgt }
    }
}
```

- [ ] **Step 4: Run test de pass**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.translationapp.engine.SupportedFlowTest"
```

Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/com/example/translationapp/engine/Engines.kt app/src/test/java/com/example/translationapp/engine/SupportedFlowTest.kt
git commit -m "feat: add supported language flows"
```

---

### Task 2: Nang `PipelineOrchestrator` tu EN/VI opposite sang `SupportedFlow`

**Files:**
- Modify: `app/src/main/java/com/example/translationapp/pipeline/PipelineOrchestrator.kt`
- Modify: `app/src/test/java/com/example/translationapp/pipeline/PipelineOrchestratorTest.kt`

- [ ] **Step 1: Cap nhat tests cho contract moi**

Trong `PipelineOrchestratorTest.kt`, doi cac call dang dung `runFromAsr(asrResult, Lang.VI)` sang:

```kotlin
val result = orchestrator.runFromAsr(
    asrResult = AsrResult("xin chao", Lang.VI, latencyMs = 12),
    flow = SupportedFlow.VI_TO_EN,
)
assertEquals(Lang.VI, result.src)
assertEquals(Lang.EN, result.tgt)
```

Them test placeholder:

```kotlin
@Test
fun `runFromAsr uses placeholder MT for VI to ZH`() = runTest {
    val orchestrator = PipelineOrchestrator(
        mt = FakeTranslator(),
        tts = FakeTtsEngine(),
        sink = FakeAudioSink(),
    )

    val result = orchestrator.runFromAsr(
        AsrResult("xin chao", Lang.VI, latencyMs = 1),
        SupportedFlow.VI_TO_ZH,
    )

    assertEquals(Lang.VI, result.src)
    assertEquals(Lang.ZH, result.tgt)
    assertEquals("你好，这是中文语音合成测试。", result.tgtText)
}
```

- [ ] **Step 2: Run tests de thay fail**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.translationapp.pipeline.PipelineOrchestratorTest"
```

Expected: FAIL vi `runFromAsr` chua nhan `SupportedFlow`.

- [ ] **Step 3: Sua orchestrator**

Trong `PipelineOrchestrator.kt`, import `SupportedFlow` va doi implementation:

```kotlin
class PipelineOrchestrator(
    private val asr: AsrEngine? = null,
    private val mt: Translator,
    private val tts: TtsEngine,
    private val sink: AudioSink,
) {
    suspend fun run(pcm: ShortArray, sampleRate: Int, flow: SupportedFlow): TurnResult =
        withContext(Dispatchers.Default) {
            val asrResult = if (flow.usesPlaceholderAsr) {
                placeholderAsr(flow)
            } else {
                requireNotNull(asr) { "ASR engine is required for raw PCM pipeline" }
                    .transcribe(pcm, sampleRate, flow.src)
            }
            runFromAsrInternal(asrResult, flow)
        }

    suspend fun runFromAsr(asrResult: AsrResult, flow: SupportedFlow): TurnResult =
        withContext(Dispatchers.Default) {
            val effectiveAsr = if (flow.usesPlaceholderAsr) placeholderAsr(flow) else asrResult
            runFromAsrInternal(effectiveAsr, flow)
        }

    private fun runFromAsrInternal(asrResult: AsrResult, flow: SupportedFlow): TurnResult {
        val mtResult = if (flow.usesPlaceholderMt) {
            placeholderMt(flow)
        } else {
            mt.translate(asrResult.text, flow.src, flow.tgt)
        }

        var started = false
        val ttsMetrics = try {
            tts.synthesizeStreaming(mtResult.text, flow.tgt) { chunk, sampleRate ->
                if (!started) {
                    sink.onStart(sampleRate)
                    started = true
                }
                sink.onChunk(chunk)
            }
        } finally {
            if (started) sink.onDone()
        }

        val result = TurnResult(
            srcText = asrResult.text,
            tgtText = mtResult.text,
            src = flow.src,
            tgt = flow.tgt,
            asrMs = asrResult.latencyMs,
            mtMs = mtResult.latencyMs,
            ttsMs = ttsMetrics.totalMs,
            ttfaMs = ttsMetrics.firstAudioMs,
        )
        runCatching {
            Log.i(
                "Metrics",
                "ASR=${result.asrMs}ms MT=${result.mtMs}ms " +
                    "TTS=${result.ttsMs}ms(ttfa=${result.ttfaMs}ms) " +
                    "E2E=${result.totalMs}ms (${flow.src}->${flow.tgt})",
            )
        }
        return result
    }

    private fun placeholderAsr(flow: SupportedFlow): AsrResult {
        val start = System.nanoTime()
        val text = when (flow) {
            SupportedFlow.ZH_TO_VI -> "你好，这是中文语音合成测试。"
            else -> error("Placeholder ASR is not configured for $flow")
        }
        return AsrResult(text, flow.src, (System.nanoTime() - start) / 1_000_000)
    }

    private fun placeholderMt(flow: SupportedFlow): MtResult {
        val start = System.nanoTime()
        val text = when (flow) {
            SupportedFlow.VI_TO_ZH -> "你好，这是中文语音合成测试。"
            SupportedFlow.ZH_TO_VI -> "Xin chào, đây là bản thử tổng hợp giọng nói tiếng Việt."
            else -> error("Placeholder MT is not configured for $flow")
        }
        return MtResult(text, (System.nanoTime() - start) / 1_000_000)
    }
}
```

- [ ] **Step 4: Run orchestrator tests**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest --tests "com.example.translationapp.pipeline.PipelineOrchestratorTest"
```

Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/com/example/translationapp/pipeline/PipelineOrchestrator.kt app/src/test/java/com/example/translationapp/pipeline/PipelineOrchestratorTest.kt
git commit -m "feat: route mt tts by supported flow"
```

---

### Task 3: Port source/target picker cua `main` vao `asr-main`

**Files:**
- Modify: `app/src/main/java/com/example/translationapp/ui/MainActivity.kt`

- [ ] **Step 1: Doi state trong MainActivity**

Thay:

```kotlin
private var srcLang = Lang.VI
```

bang:

```kotlin
private var flow = SupportedFlow.VI_TO_EN
```

Them import:

```kotlin
import com.example.translationapp.engine.SupportedFlow
```

- [ ] **Step 2: Doi UI handlers**

Trong `onCreate`, dung logic:

```kotlin
binding.btnSwap.setOnClickListener { toggleDirection() }
binding.btnTgtLang.setOnClickListener { showTargetPicker() }
binding.btnSrcLang.setOnClickListener { showSourcePicker() }
```

Them/cap nhat cac function:

```kotlin
private fun toggleDirection() {
    flow = flow.reversed()
    updateLangButtons()
}

private fun showSourcePicker() {
    val sources = SupportedFlow.entries.map { it.src }.distinct()
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.pick_language)
        .setItems(sources.map(::flagLabel).toTypedArray()) { _, which ->
            val src = sources[which]
            flow = SupportedFlow.entries.first { it.src == src }
            updateLangButtons()
        }
        .show()
}

private fun showTargetPicker() {
    val targets = SupportedFlow.targetsFor(flow.src)
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.pick_target_language)
        .setItems(targets.map(::flagLabel).toTypedArray()) { _, which ->
            flow = requireNotNull(SupportedFlow.from(flow.src, targets[which]))
            updateLangButtons()
        }
        .show()
}

private fun updateLangButtons() {
    binding.btnSrcLang.text = "${flagOf(flow.src)}  ▾"
    binding.btnTgtLang.text = "${flagOf(flow.tgt)}  ▾"
}

private fun flagOf(lang: Lang) = when (lang) {
    Lang.VI -> "🇻🇳"
    Lang.EN -> "🇺🇸"
    Lang.ZH -> "🇨🇳"
}

private fun flagLabel(lang: Lang) = when (lang) {
    Lang.VI -> "🇻🇳  Tiếng Việt"
    Lang.EN -> "🇺🇸  English"
    Lang.ZH -> "🇨🇳  中文"
}
```

- [ ] **Step 3: Giu streaming ASR nhung lay src tu flow**

Trong `startRecording`, thay local source language:

```kotlin
val selectedFlow = flow
val src = selectedFlow.src
```

Khong doi `StreamingAsrSession`, `MtContextBuffer`, `handleStreamingAsrEvent`.

- [ ] **Step 4: Doi handoff sang MT/TTS**

Thay:

```kotlin
orchestrator.runFromAsr(result.copy(text = contextText), src)
```

bang:

```kotlin
orchestrator.runFromAsr(result.copy(text = contextText), selectedFlow)
```

- [ ] **Step 5: Build de bat loi compile**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug
```

Expected: PASS.

- [ ] **Step 6: Commit**

```powershell
git add app/src/main/java/com/example/translationapp/ui/MainActivity.kt
git commit -m "feat: add source target flow picker to asr main"
```

---

### Task 4: Them TTS warm-up co guard cho `asr-main`

**Files:**
- Modify: `app/src/main/java/com/example/translationapp/ui/MainActivity.kt`
- Optionally Modify: `app/src/main/java/com/example/translationapp/engine/TtsEngineSherpa.kt`

- [ ] **Step 1: Them warm-up helper trong MainActivity**

Trong `onCreate`, sau setup UI, them:

```kotlin
warmUpTtsInBackground()
```

Them function:

```kotlin
private fun warmUpTtsInBackground() {
    lifecycleScope.launch(Dispatchers.IO) {
        for (lang in listOf(Lang.VI, Lang.EN, Lang.ZH)) {
            runCatching {
                tts.warmUp(lang)
            }.onFailure { err ->
                Log.w("MainActivity", "TTS warm-up skipped for $lang: ${err.message}", err)
            }
        }
    }
}
```

Luu y: `asr-main` truoc do tranh warm-up vi native crash co the khong catch duoc. Neu test/manual run thay native crash van xay ra, chuyen sang Task 4 Step 2.

- [ ] **Step 2: Neu native crash van co, them asset/model guard truoc khi warm-up**

Trong `TtsEngineSherpa.kt`, them method guard neu chua co:

```kotlin
fun canWarmUp(lang: Lang): Boolean = runCatching {
    resolveModelConfig(lang)
    true
}.getOrDefault(false)
```

Sau do doi helper:

```kotlin
private fun warmUpTtsInBackground() {
    lifecycleScope.launch(Dispatchers.IO) {
        for (lang in listOf(Lang.VI, Lang.EN, Lang.ZH)) {
            if (!tts.canWarmUp(lang)) {
                Log.w("MainActivity", "TTS warm-up skipped for $lang: model is not available")
                continue
            }
            runCatching {
                tts.warmUp(lang)
            }.onFailure { err ->
                Log.w("MainActivity", "TTS warm-up failed for $lang: ${err.message}", err)
            }
        }
    }
}
```

Neu `resolveModelConfig` la private va khong phu hop expose, tao method guard bang cach kiem tra cung duong model/config ma `warmUp` dang dung. Khong goi native init neu asset thieu.

- [ ] **Step 3: Verify build**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug
```

Expected: PASS.

- [ ] **Step 4: Verify runtime log**

Run app tren emulator/device, mo app 1 lan, roi xem log:

```powershell
adb logcat -d -s MainActivity Metrics
```

Expected:
- Khong crash trong startup.
- Neu model san sang: co log warm-up thanh cong hoac khong co warning.
- Neu model thieu: co warning `TTS warm-up skipped`, app van mo duoc.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/com/example/translationapp/ui/MainActivity.kt app/src/main/java/com/example/translationapp/engine/TtsEngineSherpa.kt
git commit -m "feat: warm up tts safely on asr main"
```

---

### Task 5: Lam ro placeholder va streaming scope trong UI/log

**Files:**
- Modify: `app/src/main/java/com/example/translationapp/ui/MainActivity.kt`
- Modify: `app/src/main/res/values/strings.xml`

- [ ] **Step 1: Them log khi flow dung placeholder**

Trong `startRecording`, sau `val selectedFlow = flow`, them:

```kotlin
if (selectedFlow.usesPlaceholderAsr || selectedFlow.usesPlaceholderMt) {
    Log.w(
        "MainActivity",
        "Selected flow $selectedFlow uses placeholder: " +
            "placeholderAsr=${selectedFlow.usesPlaceholderAsr} " +
            "placeholderMt=${selectedFlow.usesPlaceholderMt}",
    )
}
```

- [ ] **Step 2: Them toast nhe khi user chon placeholder flow**

Trong `showTargetPicker`, sau khi set `flow`, them:

```kotlin
if (flow.usesPlaceholderAsr || flow.usesPlaceholderMt) {
    toast(getString(R.string.placeholder_flow_notice))
}
```

Trong `strings.xml`, them:

```xml
<string name="placeholder_flow_notice">Flow này đang dùng phần mô phỏng cho bước chưa có model thật.</string>
```

- [ ] **Step 3: Build**

Run:

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug
```

Expected: PASS.

- [ ] **Step 4: Commit**

```powershell
git add app/src/main/java/com/example/translationapp/ui/MainActivity.kt app/src/main/res/values/strings.xml
git commit -m "chore: label placeholder translation flows"
```

---

### Task 6: Cap nhat docs va benchmark boundary

**Files:**
- Modify: `docs/mt_context_buffer_benchmark_report_vi.md`
- Create: `docs/asr_main_vi_zh_zhi_vi_plan_notes_vi.md`

- [ ] **Step 1: Cap nhat report buffer**

Them doan sau vao `docs/mt_context_buffer_benchmark_report_vi.md`:

```markdown
## Phạm vi sau khi thêm VI-ZH/ZH-VI

Benchmark MT context buffer hiện tại chỉ đo trên dữ liệu EN/VI đã có transcript ASR và MT signal. Khi thêm flow VI-ZH và ZH-VI cho `asr-main`, kết quả benchmark EN/VI không được tự động suy ra cho tiếng Trung.

> Cập nhật 2026-06-18: sau `9ce16de`, đọc `asr-main` ở đoạn này như tên nhánh
> lịch sử. VI-ZH/ZH-VI hiện nằm trong kiến trúc live interpreter trên `main`.

Quy ước đánh giá:
- EN/VI: tiếp tục dùng số liệu hiện tại cho buffer ngữ cảnh.
- VI-ZH/ZH-VI placeholder: chỉ dùng để kiểm tra wiring UI/pipeline/TTS, không dùng để kết luận chất lượng dịch.
- VI-ZH/ZH-VI model thật: cần benchmark riêng với số mẫu thật, tách metric ASR, MT, TTS, TTFA và tỷ lệ câu cụt trước MT.
```

- [ ] **Step 2: Tao note tieng Viet cho teammate**

Tao `docs/asr_main_vi_zh_zhi_vi_plan_notes_vi.md`:

```markdown
# Ghi chú kế hoạch VI-ZH/ZH-VI cho asr-main

`asr-main` là nhánh phát triển streaming ASR. Vì vậy flow mới phải giữ nguyên đường đi:

Mic hoặc WAV -> Streaming ASR -> MT context buffer -> MT -> Streaming TTS

Không quay lại kiểu xử lý raw PCM trọn lượt của nhánh `main`.

Phần lấy từ `main`:
- `SupportedFlow` để chọn source/target rõ ràng.
- VI-ZH và ZH-VI placeholder flow để kiểm tra wiring.
- TTS warm-up để giảm độ trễ lượt phát đầu, nhưng phải có guard để không crash startup.

Phần giữ từ `asr-main`:
- `StreamingAsrSession`.
- `MtContextBuffer`.
- `runFromAsr(...)`.
- Log partial/final/MT signal phục vụ benchmark streaming.
```

- [ ] **Step 3: Commit**

```powershell
git add docs/mt_context_buffer_benchmark_report_vi.md docs/asr_main_vi_zh_zhi_vi_plan_notes_vi.md
git commit -m "docs: document asr main vi zh plan"
```

---

### Task 7: Full verification

**Files:**
- No direct file edits.

- [ ] **Step 1: Run unit tests**

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
$env:TMP='D:\tmp'
$env:TEMP='D:\tmp'
$env:GRADLE_OPTS='-Djava.io.tmpdir=D:\tmp -Dorg.gradle.workers.max=1'
.\gradlew.bat :app:testDebugUnitTest
```

Expected: PASS.

- [ ] **Step 2: Build APK**

```powershell
$env:JAVA_HOME='D:\Android\Android Studio\jbr'
$env:TMP='D:\tmp'
$env:TEMP='D:\tmp'
$env:GRADLE_OPTS='-Djava.io.tmpdir=D:\tmp -Dorg.gradle.workers.max=1'
.\gradlew.bat :app:assembleDebug
```

Expected: PASS.

- [ ] **Step 3: Manual runtime smoke cho UI flow**

Run app tren emulator/device:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.example.translationapp/.ui.MainActivity
```

Expected:
- Source picker hien VI, EN, ZH.
- VI target co EN va ZH.
- ZH target co VI.
- EN target co VI.
- Chon VI-ZH/ZH-VI co warning/notice placeholder.
- App khong crash trong startup warm-up.

- [ ] **Step 4: Manual runtime smoke cho EN/VI streaming**

Chay mot file/mic EN/VI da dung truoc day.

Expected log:
- Co ASR final segment.
- Co MT context ready neu buffer gom duoc context.
- Co Metrics `ASR=... MT=... TTS=... E2E=... (VI->EN)` hoac `(EN->VI)`.

- [ ] **Step 5: Manual runtime smoke cho VI-ZH/ZH-VI placeholder**

Chon VI-ZH hoac ZH-VI va chay.

Expected:
- UI co output dich placeholder.
- TTS duoc goi voi target language dung.
- Log co warning placeholder.
- Khong dung ket qua nay de claim chat luong MT that.

- [ ] **Step 6: Commit neu co thay doi nho sau verification**

```powershell
git status --short
git add <files-da-sua-sau-verification>
git commit -m "fix: stabilize vi zh flow verification"
```

---

## Thu tu uu tien

1. Task 1 -> Task 2 -> Task 3: bat buoc, de VI-ZH/ZH-VI co wiring dung trong pipeline.
2. Task 4: nen lam ngay sau do vi day la phan `main` dang hon `asr-main`.
3. Task 5: bat buoc neu con dung placeholder, de nguoi dung khong nham la model that.
4. Task 6 -> Task 7: bat buoc truoc khi push.

## Rủi ro và cách xử lý

- **Rui ro native crash khi warm-up TTS:** neu `runCatching` khong chan duoc native crash, khong warm-up bang cach goi native truc tiep trong `onCreate`. Them model guard truoc, hoac warm-up cham sau khi user bat dau luot dau tien.
- **Rui ro ZH ASR chua co model streaming:** `ZH_TO_VI` phai duoc gan placeholder ASR ro rang. Khong dua vao benchmark ASR EN/VI de claim ZH.
- **Rui ro context buffer ap dung sai cho ZH:** truoc mat chi can buffer cho EN/VI real ASR. Neu ZH real ASR duoc them sau, tao test punctuation/weak-ending rieng cho ZH.
- **Rui ro UI lam mat tinh streaming:** khong copy lai `orchestrator.run(pcm, sampleRate, flow)` cua `main` vao luong mic chinh. Luong mic chinh cua `asr-main` phai tiep tuc dung `StreamingAsrSession`.

## Self-review

- Spec coverage: co VI-ZH, ZH-VI, warm-up, va port nhung phan non-ASR tot hon tu `main` vao `asr-main`.
- Placeholder scan: khong co TBD/TODO; cac flow placeholder duoc dinh nghia cu the.
- Type consistency: `SupportedFlow` duoc tao o Task 1, `PipelineOrchestrator.runFromAsr(..., flow)` dung o Task 2/3, `MainActivity.flow` dung o Task 3/4/5.
- Streaming boundary: plan khong thay `StreamingAsrSession` bang ASR raw PCM cua `main`.
