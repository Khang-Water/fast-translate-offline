package com.example.translationapp.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import android.widget.ProgressBar
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.animation.OvershootInterpolator
import android.graphics.drawable.ClipDrawable
import android.view.Gravity
import android.animation.ValueAnimator
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.translationapp.R
import com.example.translationapp.audio.AudioRecorder
import com.example.translationapp.audio.EchoCanceller
import com.example.translationapp.audio.MicLevelMeter
import com.example.translationapp.audio.StreamingAudioPlayer
import com.example.translationapp.databinding.ActivityInterpreterBinding
import com.example.translationapp.debug.DebugBus
import com.example.translationapp.engine.AsrResult
import com.example.translationapp.engine.Lang
import com.example.translationapp.engine.OnnxTranslator
import com.example.translationapp.engine.SupportedFlow
import com.example.translationapp.engine.TtsEngineSherpa
import com.example.translationapp.engine.VibertCapuRestorer
import com.example.translationapp.feature_asr.AsrRegistry
import com.example.translationapp.feature_asr.runtime.RuntimeStats
import com.example.translationapp.feature_asr.streaming.AsrSegmentMetrics
import com.example.translationapp.feature_asr.streaming.NamoTurnDetector
import com.example.translationapp.feature_asr.streaming.SemanticTurnDetector
import com.example.translationapp.feature_asr.streaming.StreamingAsrEvent
import com.example.translationapp.feature_asr.streaming.StreamingAsrSession
import com.example.translationapp.feature_asr.streaming.StreamingTranscriptCache
import com.example.translationapp.pipeline.AudioSink
import com.example.translationapp.pipeline.DeferredAudioSink
import com.example.translationapp.pipeline.PipelineOrchestrator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Kotoba-style push-to-talk shell for Interpreter mode.
 *
 * Production ASR uses StreamingAsrSession on-device. TTS and MT also run on-device.
 */
class MainActivity : AppCompatActivity() {
    private enum class CaptureMode {
        LIVE,
        PTT,
    }

    private data class PendingAsrSegment(
        val index: Int,
        val text: String,
        val metrics: AsrSegmentMetrics? = null,
    )

    private data class ActiveInterpreterCapture(
        val generation: Int,
        val flow: SupportedFlow,
        val session: StreamingAsrSession,
        val segmentChannel: Channel<PendingAsrSegment>,
        val consumer: Job,
    )

    private lateinit var binding: ActivityInterpreterBinding

    private var flow = SupportedFlow.VI_TO_EN
    private var ttsEnabled = true       // headphones toggle: có phát audio TTS hay không

    private val finalizedAsrSegments = mutableListOf<String>()
    // Whole-session transcript: one finalized translated segment per entry,
    // rendered stacked with a blank line between each (one paragraph per segment).
    private val transcriptHistory = mutableListOf<String>()
    // Streaming-only ASR: no offline final/rescore recognizer is ever instantiated, keeping the
    // native floor low (no EN ~126MB / VI ~33MB offline model, no ratcheting arena, no finalPcm).
    private var isMicReleased = true
    private var glowAnimator: android.animation.ObjectAnimator? = null

    @Volatile
    private var lastVoiceTimeMs = 0L
    @Volatile
    private var hasHeardVoice = false
    @Volatile
    private var interpreterActive = false
    @Volatile
    private var latestReleasedSegmentIndex = -1
    @Volatile
    private var nextCaptureGeneration = 0
    @Volatile
    private var activeCaptureGeneration = 0
    @Volatile
    private var suppressMicUntilMs = 0L
    @Volatile
    private var bargeInRearmAtMs = 0L
    // End of the echo-gating window: extends past playback-stop to cover the TTS tail still
    // leaving the speaker + room reverb (see AEC_TAIL_HANGOVER_MS).
    @Volatile
    private var playbackEchoUntilMs = 0L
    // Throttle for the playback double-talk gate log (tuning aid).
    private var lastAecGateLogMs = 0L
    private var bargeInConsecutiveChunks = 0

    private var smoothedMicLevel = 0f

    /**
     * Sink TTS streaming: TÁI DÙNG 1 StreamingAudioPlayer xuyên các lượt (track tạo 1 lần,
     * stop() giữ track) -> bỏ cấp phát AudioTrack mỗi lượt khỏi TTFA. Gate bằng ttsEnabled:
     * tắt -> không enqueue lệnh phát (synth vẫn chạy -> metrics vẫn đo). Callback off-main OK.
     */
    private val echoCanceller by lazy { EchoCanceller() }
    private val player = StreamingAudioPlayer(
        onFarEnd = { pcm, sampleRate -> echoCanceller.onFarEnd(pcm, sampleRate) },
    )
    private val sink = object : AudioSink {
        override fun onStart(sampleRate: Int) { if (ttsEnabled) player.start(sampleRate) }
        override fun onChunk(pcm: FloatArray) { if (ttsEnabled) player.write(pcm) }
        override fun onDone() { if (ttsEnabled) player.stop() }
    }
    // Push-to-talk: synth TTS theo từng ASR segment trong lúc GIỮ nút nhưng phát TRỄ;
    // THẢ nút mới phát (phần đã buffer phát ngay, đuôi synth stream live).
    private val deferredSink = DeferredAudioSink(player, isEnabled = { ttsEnabled })

    // ASR registry owns local streaming recognizers; models are bundled in app assets.
    private val tts by lazy { TtsEngineSherpa(applicationContext) }
    private val asrRegistry by lazy { AsrRegistry(applicationContext) }

    // Shared VI capitalization/punctuation restorer. One model instance serves both the turn
    // detector (case + punctuation) and the MT-input case-only pass below.
    private val capuRestorer by lazy { VibertCapuRestorer(applicationContext) }

    // Semantic VAD: Namo turn detector per language. Null-safe in the controller; failure-safe in the impl.
    private val viTurnDetector by lazy { NamoTurnDetector.forVietnamese(applicationContext, capuRestorer) }
    private val zhTurnDetector by lazy { NamoTurnDetector.forChinese(applicationContext) }
    private val enTurnDetector by lazy { NamoTurnDetector.forEnglish(applicationContext) }

    /**
     * Chỉ khôi phục HOA (case), KHÔNG thêm dấu câu. Gọi khi segment ASR đã CHỐT (isFinal)
     * ngay trước khi flush qua MT. Bỏ dấu câu khỏi input MT vì: (1) MT VI->EN/ZH dịch
     * EN/ZH nên dấu của câu nguồn không tới Piper; (2) TTS chỉ stream theo dấu của MT
     * OUTPUT (opus-mt tự sinh dấu), không phụ thuộc dấu nguồn. Turn detector vẫn dùng
     * restore() ĐẦY ĐỦ (case + punc) riêng trong SemanticTurnDetector — không động ở đây.
     */
    private fun restoreCaseIfVi(lang: Lang, text: String): String =
        if (lang == Lang.VI) capuRestorer.restoreCaseOnly(text) else text

    // MT thật: OPUS-MT on-device qua ONNX Runtime (cần models qua scripts/setup-models.sh).
    private val mt by lazy { OnnxTranslator(applicationContext) }

    // Neural VI inverse-text-normalizer (spoken-norm). Used for VI source text; falls
    // back to rule-based MtInputNormalizer if assets missing or inference fails.
    private val spokenNorm by lazy { com.example.translationapp.engine.SpokenNormVi(applicationContext) }

    // Placeholder/legacy: phát ngay (sink). Push-to-talk streaming: phát trễ (deferredSink).
    private val orchestrator by lazy {
        PipelineOrchestrator(
            mt = mt,
            tts = tts,
            sink = sink,
            shouldSynthesizeTts = ::shouldSynthesizeTts,
            spokenNorm = spokenNorm,
        )
    }
    private fun incrementalOrchestratorFor(captureGeneration: Int) =
        PipelineOrchestrator(
            mt = mt,
            tts = tts,
            sink = captureGuardedSink(captureGeneration),
            shouldSynthesizeTts = { flow ->
                isCurrentCapture(captureGeneration) && shouldSynthesizeTts(flow)
            },
            spokenNorm = spokenNorm,
        )

    private fun captureGuardedSink(captureGeneration: Int) = object : AudioSink {
        override fun onStart(sampleRate: Int) {
            if (isCurrentCapture(captureGeneration)) deferredSink.onStart(sampleRate)
        }

        override fun onChunk(pcm: FloatArray) {
            if (isCurrentCapture(captureGeneration)) deferredSink.onChunk(pcm)
        }

        override fun onDone() {
            if (isCurrentCapture(captureGeneration)) deferredSink.onDone()
        }
    }

    // Single reusable recorder: built once (buffer + input-device query), reused every turn.
    // Avoids per-press AudioRecord allocation that used to block the UI thread on button-down.
    private val sharedRecorder by lazy { AudioRecorder(applicationContext) }
    private var recorder: AudioRecorder? = null
    private var currentStreamingSession: StreamingAsrSession? = null
    private var activeCaptureMode: CaptureMode? = null
    private var modelLoadJob: Job? = null
    private var siteTransitionJob: Job? = null
    private var memoryTrimJob: Job? = null
    @Volatile private var modelsReady = false
    @Volatile
    private var activeInterpreterCapture: ActiveInterpreterCapture? = null
    // Push-to-talk re-entry guard: between ACTION_UP and setMicProcessing() the FAB is
    // still enabled, so a fast second ACTION_DOWN could start a new session sharing the
    // same registry recognizer while finish() is still running on the previous one.
    private var turnActive = false
    // True between PTT button ACTION_DOWN and ACTION_UP. Push-to-talk buffers MT+TTS while held
    // (deferredSink not released) and flushes on release; Live mode releases per-segment instead.
    private var pttHeld = false
    private var ttsItem: MenuItem? = null   // toolbar headphones toggle
    private var lastMicLevelUiMs = 0L

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) toast(getString(R.string.mic_permission_required))
            requestBluetoothAudioPermissionOnce()
        }

    private val bluetoothAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) toast(getString(R.string.bluetooth_mic_permission_denied))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInterpreterBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        // Left-corner nav icon opens an options popup (currently: full debug console).
        binding.toolbar.setNavigationOnClickListener { showNavMenu() }

        // Edge-to-edge (targetSdk 36): chèn padding system bars -> toolbar không đụng status
        // bar, langBar không đụng nút điều hướng Android.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom, left = bars.left, right = bars.right)
            insets
        }

        updateLangButtons()
        setMicRecording(false)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            requestBluetoothAudioPermissionOnce()
        }

        binding.btnMic.setOnClickListener {
            if (turnActive && !interpreterActive) return@setOnClickListener
            if (interpreterActive) {
                stopInterpreterSession()
            } else {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    return@setOnClickListener
                }
                startInterpreterSession()
            }
        }

        binding.btnPtt.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startPtt()
                    view.performClick()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopPtt()
                    true
                }
                else -> false
            }
        }

        binding.btnSwap.setOnClickListener { toggleDirection() }
        binding.btnTgtLang.setOnClickListener { showTargetPicker() }
        binding.btnSrcLang.setOnClickListener { showSourcePicker() }

        binding.vBottomGlow.post {
            binding.vBottomGlow.pivotY = binding.vBottomGlow.height.toFloat()
            binding.vBottomGlow.pivotX = binding.vBottomGlow.width.toFloat() / 2f
        }

        lifecycleScope.launch(Dispatchers.IO) {
            File(filesDir, "models/asr_offline").deleteRecursively()
        }

        // Initial warmup of the default language pair on startup.
        // loadModelsForFlow drives the loading-screen flag animation and warms
        // ASR + MT + TTS + VAD for the flow (supersedes the old warmUp*InBackground calls).
        // TTS warmup is safe now that buildEngine() loads VI/ZH voices with the cpu
        // provider directly (historical native aborts came from xnnpack on those models).
        //
        // preloadReversed = true: warm BOTH directions of the pair (EN↔VI) at startup so the
        // first swap is instant — no mid-session ASR/MT/TTS reload.
        // This intentionally trades RAM for deterministic live hotswap. Offline ASR is not
        // packaged, and ORT arenas are disabled, but both flow stacks remain resident.
        // Reverse turn detector is included: live hotswap requires every reverse-flow dependency
        // resident before session starts.
        loadModelsForFlow(flow, preloadReversed = true) {
            Log.i("MainActivity", "Initial flow models warmed up and ready.")
        }

        observeDebugHud()
    }

    /**
     * Drive the on-screen debug HUD from [DebugBus] + [RuntimeStats]. Rendering is gated on the
     * HUD being VISIBLE so a hidden HUD costs nothing. Mirrors DebugActivity.observe().
     */
    private fun observeDebugHud() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    DebugBus.turns.collectLatest { turns ->
                        if (binding.debugHud.visibility == View.VISIBLE) renderHudTurns(turns)
                    }
                }
                launch {
                    DebugBus.workflowEvents.collectLatest { events ->
                        if (binding.debugHud.visibility == View.VISIBLE) {
                            binding.tvHudWorkflow.text = events.lastOrNull()
                                ?.let { "t=%.1fs  ${it.stage}  ${it.detail}".format(it.tElapsedMs / 1000.0) }
                                ?: "—"
                        }
                    }
                }
                // Live RAM poll while STARTED (suspends when backgrounded).
                launch {
                    while (true) {
                        if (binding.debugHud.visibility == View.VISIBLE) renderHudRam()
                        delay(1000L)
                    }
                }
            }
        }
    }

    private fun renderHudTurns(turns: List<DebugBus.TurnEntry>) {
        if (turns.isEmpty()) {
            binding.tvHudHead.text = "turns: 0"
            binding.tvHudStages.text = "ASR — · sNorm — · MT — · vNorm — · TTS —"
            return
        }
        val last = turns.last()
        val n = turns.size
        fun avg(sel: (DebugBus.TurnEntry) -> Long): Long = turns.sumOf(sel) / n
        binding.tvHudHead.text = "turns: $n   ${last.src}→${last.tgt}   E2E ${avg { it.totalMs }}ms (last ${last.totalMs}ms)"
        binding.tvHudStages.text = buildString {
            append("ASR ${avg { it.asrMs }} · sNorm ${avg { it.spokenNormMs }} · ")
            append("MT ${avg { it.mtMs }} · vNorm ${avg { it.ttsNormMs }} · ")
            append("TTS ${avg { it.ttsMs }} (rtf ${"%.2f".format(last.ttsRtf)}, ttfa ${avg { it.ttfaMs }})")
        }
    }

    private fun renderHudRam() {
        val pss = RuntimeStats.currentPssMb()
        val native = RuntimeStats.nativeHeapMb()
        binding.tvHudRam.text = "RAM  PSS ${pss ?: "—"} MB · native ${native ?: "—"} MB"
    }

    override fun onDestroy() {
        recorder?.requestStop()
        sharedRecorder.release()
        currentStreamingSession?.release()
        echoCanceller.release()
        player.release()
        val activeLoad = modelLoadJob
        activeLoad?.cancel()
        val cleanup = MODEL_CLEANUP_SCOPE.launch {
            activeLoad?.join()
            releaseAllMainModels()
        }
        PREVIOUS_MAIN_MODEL_CLEANUP = cleanup
        cleanup.invokeOnCompletion {
            if (PREVIOUS_MAIN_MODEL_CLEANUP === cleanup) PREVIOUS_MAIN_MODEL_CLEANUP = null
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (modelsReady || modelLoadJob?.isActive == true || siteTransitionJob?.isActive == true ||
            memoryTrimJob?.isActive == true
        ) return
        if (isSiteSessionActive()) {
            binding.btnMic.isEnabled = false
            binding.btnPtt.isEnabled = false
            toast(getString(R.string.site_session_still_active))
            return
        }
        loadModelsForFlow(flow, preloadReversed = true) {
            Log.i("MainActivity", "Bidirectional models restored after resume.")
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        ttsItem = menu.findItem(R.id.action_headphones)
        updateTtsIcon()
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_headphones -> { toggleTts(); true }
        else -> super.onOptionsItemSelected(item)
    }

    /** Popup anchored to the toolbar nav icon. Toggles the on-screen debug HUD overlay. */
    private fun showNavMenu() {
        PopupMenu(this, binding.toolbar).apply {
            menuInflater.inflate(R.menu.menu_nav, menu)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_site_session -> {
                        openSiteSession()
                        true
                    }
                    R.id.action_debug -> {
                        toggleDebugHud()
                        true
                    }
                    else -> false
                }
            }
            show()
        }
    }

    private fun toggleDebugHud() {
        val show = binding.debugHud.visibility != View.VISIBLE
        binding.debugHud.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            // Render immediately from current state instead of waiting for the next turn/poll tick.
            renderHudTurns(DebugBus.turns.value)
            renderHudRam()
        }
    }

    private fun openSiteSession() {
        if (siteTransitionJob?.isActive == true) return
        if (interpreterActive || turnActive) stopInterpreterSession()
        modelsReady = false
        binding.btnMic.isEnabled = false
        binding.btnPtt.isEnabled = false
        binding.loadingOverlay.visibility = View.VISIBLE
        binding.loadingOverlay.alpha = 1f
        binding.tvLoadingSubtitle.setText(R.string.site_releasing_main_models)

        val activeLoad = modelLoadJob
        activeLoad?.cancel()
        siteTransitionJob = lifecycleScope.launch(Dispatchers.IO) {
            PREVIOUS_MAIN_MODEL_CLEANUP?.join()
            activeLoad?.join()
            releaseAllMainModels()
            withContext(Dispatchers.Main) {
                modelLoadJob = null
                siteTransitionJob = null
                binding.loadingOverlay.visibility = View.GONE
                startActivity(Intent(this@MainActivity, SiteSessionActivity::class.java))
            }
        }
    }

    private fun releaseAllMainModels() {
        asrRegistry.release()
        mt.close()
        tts.releaseAll()
        spokenNorm.close()
        releaseTurnDetectorsExcept(emptySet())
        capuRestorer.release()
        modelsReady = false
    }

    private fun isSiteSessionActive(): Boolean =
        getSharedPreferences(SITE_PREFS, MODE_PRIVATE).getBoolean(SITE_SESSION_ACTIVE, false)

    // ---- Language bar ----

    private fun toggleDirection() {
        if (interpreterActive && turnActive) {
            hotswapLiveDirection()
            return
        }
        if (interpreterActive || turnActive) stopInterpreterSession()
        val nextFlow = flow.reversed()
        // Keep BOTH directions resident across the swap (matches startup preload) so swapping back
        // is instant. Without this, the default trim releases the reverse ASR/MT/TTS/spoken-norm and
        // the next toggle has to reload them.
        loadModelsForFlow(nextFlow, preloadReversed = true) {
            flow = nextFlow
            updateLangButtons()
            resetDisplay()
        }
    }

    private fun hotswapLiveDirection() {
        val nextFlow = flow.reversed()
        val oldCapture = activeInterpreterCapture
        if (oldCapture == null || !isCurrentCapture(oldCapture.generation)) {
            Log.w("MainActivity", "Live direction swap ignored: no active capture holder")
            toast(getString(R.string.swap_not_ready))
            return
        }
        if (!isFlowResident(nextFlow)) {
            Log.w("MainActivity", "Live direction swap ignored: reverse flow not resident $nextFlow")
            toast(getString(R.string.reverse_loading))
            return
        }

        val nextGeneration = ++nextCaptureGeneration
        activeCaptureGeneration = nextGeneration

        oldCapture.session.discard()
        oldCapture.segmentChannel.close()
        oldCapture.session.release()
        deferredSink.discardBuffered()

        finalizedAsrSegments.clear()
        latestReleasedSegmentIndex = -1
        isMicReleased = false
        suppressMicUntilMs = 0L
        playbackEchoUntilMs = 0L
        bargeInConsecutiveChunks = 0
        bargeInRearmAtMs = 0L
        echoCanceller.clearFarEnd()

        val nextCapture = createActiveInterpreterCapture(nextFlow, nextGeneration)
        activeInterpreterCapture = nextCapture
        currentStreamingSession = nextCapture.session
        nextCapture.session.prepare()

        flow = nextFlow
        updateLangButtons()
        clearLiveAsr()
        DebugBus.addWorkflow("session:hotswap", "${oldCapture.flow.src}->${oldCapture.flow.tgt} to ${nextFlow.src}->${nextFlow.tgt}")
    }

    private fun showSourcePicker() {
        val sources = SupportedFlow.entries.map { it.src }.distinct()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pick_language)
            .setItems(sources.map(::flagLabel).toTypedArray()) { _, which ->
                val src = sources[which]
                val nextFlow = SupportedFlow.entries.first { it.src == src }
                if (interpreterActive || turnActive) stopInterpreterSession()
                loadModelsForFlow(nextFlow, preloadReversed = true) {
                    flow = nextFlow
                    updateLangButtons()
                    resetDisplay()
                    warnIfPlaceholderFlow(flow)
                }
            }
            .show()
    }

    private fun showTargetPicker() {
        val targets = SupportedFlow.targetsFor(flow.src)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pick_target_language)
            .setItems(targets.map(::flagLabel).toTypedArray()) { _, which ->
                val nextFlow = requireNotNull(SupportedFlow.from(flow.src, targets[which]))
                if (interpreterActive || turnActive) stopInterpreterSession()
                loadModelsForFlow(nextFlow, preloadReversed = true) {
                    flow = nextFlow
                    updateLangButtons()
                    resetDisplay()
                    warnIfPlaceholderFlow(flow)
                }
            }
            .show()
    }

    private fun resetDisplay() {
        transcriptHistory.clear()
        binding.tvMainDisplay.visibility = View.GONE
        binding.tvMainDisplay.text = ""
        binding.tvIdlePrompt.visibility = View.VISIBLE
        clearLiveAsr()
    }

    /** Show raw streaming ASR words (source language) live, below the MT output. */
    private fun showLiveAsr(text: String) {
        if (text.isBlank()) return
        binding.tvIdlePrompt.visibility = View.GONE
        binding.asrCaptionBand.visibility = View.VISIBLE
        binding.tvLiveAsr.text = text
        // Keep the newest words in view as the caption grows.
        binding.asrCaptionBand.post {
            binding.asrCaptionBand.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun clearLiveAsr() {
        binding.tvLiveAsr.text = ""
        binding.asrCaptionBand.visibility = View.GONE
    }

    private fun flagDrawableOf(lang: Lang): Int = when (lang) {
        Lang.VI -> R.drawable.flag_vi
        Lang.EN -> R.drawable.flag_en
        Lang.ZH -> R.drawable.flag_zh
    }

    private fun showFinalTranslation() {
        // Stack every finalized segment, one paragraph each (blank line between).
        val fullText = transcriptHistory.joinToString("\n\n") { it.trim() }.trim()
        if (fullText.isNotEmpty()) {
            binding.tvIdlePrompt.visibility = View.GONE
            binding.tvMainDisplay.visibility = View.VISIBLE
            binding.tvMainDisplay.text = fullText
            binding.tvMainDisplay.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            binding.tvMainDisplay.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 36f)

            // Bounce only the first paragraph in; later paragraphs just append and
            // auto-scroll so the growing transcript doesn't re-animate on every segment.
            if (transcriptHistory.size <= 1) {
                binding.tvMainDisplay.alpha = 0f
                binding.tvMainDisplay.scaleX = 0.9f
                binding.tvMainDisplay.scaleY = 0.9f
                binding.tvMainDisplay.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(300)
                    .setInterpolator(OvershootInterpolator())
                    .start()
            } else {
                binding.tvMainDisplay.alpha = 1f
                binding.tvMainDisplay.scaleX = 1f
                binding.tvMainDisplay.scaleY = 1f
            }
            // Keep the newest paragraph in view.
            binding.scrollMainDisplay.post {
                binding.scrollMainDisplay.fullScroll(View.FOCUS_DOWN)
            }
        }
    }

    private fun loadModelsForFlow(
        targetFlow: SupportedFlow,
        preloadReversed: Boolean = false,
        onComplete: () -> Unit
    ) {
        if (modelLoadJob?.isActive == true) {
            Log.w("MainActivity", "Model load already active; ignoring duplicate request for $targetFlow")
            return
        }
        modelsReady = false
        binding.btnMic.isEnabled = false
        binding.btnPtt.isEnabled = false

        val src = targetFlow.src
        val tgt = targetFlow.tgt
        val reversedFlow = targetFlow.reversed()

        val srcRes = flagDrawableOf(src)
        val tgtRes = flagDrawableOf(tgt)

        val semanticVadSrc = semanticTurnDetectorFor(src)
        val semanticVadTgt = semanticTurnDetectorFor(tgt)
        val preloadReversedFlow = preloadReversed && SupportedFlow.from(tgt, src) != null

        // Count source tasks
        var srcTotal = 0
        var srcLoaded = 0
        val srcAsrOk = asrRegistry.isWarmedUp(src)
        val srcMtOk = mt.isWarmedUp(tgt, src)
        val srcTtsOk = tts.isWarmedUp(src)
        val srcVadOk = semanticVadSrc is NamoTurnDetector &&
            semanticVadSrc.isWarmedUp() &&
            (src != Lang.VI || capuRestorer.isWarmedUp())
        val srcSpokenNormOk = spokenNorm.isReady()

        if (!targetFlow.usesPlaceholderAsr) {
            srcTotal++
            if (srcAsrOk) srcLoaded++
        }
        if (preloadReversedFlow && !reversedFlow.usesPlaceholderMt) {
            srcTotal++
            if (srcMtOk) srcLoaded++
        }
        if (preloadReversedFlow && canWarmTts(reversedFlow)) {
            srcTotal++
            if (srcTtsOk) srcLoaded++
        }
        if (semanticVadSrc is NamoTurnDetector) {
            srcTotal++
            if (srcVadOk) srcLoaded++
        }
        if (src == Lang.VI) {
            srcTotal++
            if (srcSpokenNormOk) srcLoaded++
        }

        // Count target tasks
        var tgtTotal = 0
        var tgtLoaded = 0
        val tgtAsrOk = asrRegistry.isWarmedUp(tgt)
        val tgtMtOk = mt.isWarmedUp(src, tgt)
        val tgtTtsOk = tts.isWarmedUp(tgt)
        val tgtSpokenNormOk = srcSpokenNormOk
        val tgtVadOk = semanticVadTgt is NamoTurnDetector &&
            semanticVadTgt.isWarmedUp() &&
            (tgt != Lang.VI || capuRestorer.isWarmedUp())

        if (preloadReversedFlow && !reversedFlow.usesPlaceholderAsr) {
            tgtTotal++
            if (tgtAsrOk) tgtLoaded++
        }
        if (!targetFlow.usesPlaceholderMt) {
            tgtTotal++
            if (tgtMtOk) tgtLoaded++
        }
        if (canWarmTts(targetFlow)) {
            tgtTotal++
            if (tgtTtsOk) tgtLoaded++
        }
        if (preloadReversedFlow && tgt == Lang.VI) {
            tgtTotal++
            if (tgtSpokenNormOk) tgtLoaded++
        }
        if (preloadReversedFlow && semanticVadTgt is NamoTurnDetector) {
            tgtTotal++
            if (tgtVadOk) tgtLoaded++
        }

        Log.i("MainActivity", "loadModelsForFlow(targetFlow=$targetFlow, reversedFlow=$reversedFlow): " +
                "srcTotal=$srcTotal, srcLoaded=$srcLoaded (Asr=$srcAsrOk, Mt=$srcMtOk, Tts=$srcTtsOk, Vad=$srcVadOk, Norm=$srcSpokenNormOk), " +
                "tgtTotal=$tgtTotal, tgtLoaded=$tgtLoaded (Asr=$tgtAsrOk, Mt=$tgtMtOk, Tts=$tgtTtsOk, Vad=$tgtVadOk, Norm=$tgtSpokenNormOk)")

        if (srcLoaded == srcTotal && tgtLoaded == tgtTotal) {
            Log.i("MainActivity", "All models already loaded for $targetFlow. Instant swap.")
            modelsReady = true
            binding.btnMic.isEnabled = true
            binding.btnPtt.isEnabled = true
            onComplete()
            return
        }

        var currentSrcLevel = if (srcTotal > 0) (srcLoaded.toFloat() / srcTotal * 10000).toInt() else 10000
        var currentTgtLevel = if (tgtTotal > 0) (tgtLoaded.toFloat() / tgtTotal * 10000).toInt() else 10000

        runOnUiThread {
            binding.loadingOverlay.visibility = View.VISIBLE
            binding.loadingOverlay.alpha = 1f

            // Set background (light/opaque) flags
            binding.ivSrcFlagBg.setImageResource(srcRes)
            binding.ivTgtFlagBg.setImageResource(tgtRes)

            // Wrap foreground flag drawables in ClipDrawable
            val srcOriginal = ContextCompat.getDrawable(this, srcRes)!!
            val srcClip = ClipDrawable(srcOriginal, Gravity.LEFT, ClipDrawable.HORIZONTAL)
            binding.ivSrcFlagFg.setImageDrawable(srcClip)
            srcClip.level = currentSrcLevel

            val tgtOriginal = ContextCompat.getDrawable(this, tgtRes)!!
            val tgtClip = ClipDrawable(tgtOriginal, Gravity.LEFT, ClipDrawable.HORIZONTAL)
            binding.ivTgtFlagFg.setImageDrawable(tgtClip)
            tgtClip.level = currentTgtLevel

            // Update loading status text with ⇄ arrow
            val hasAnyModelLoaded = asrRegistry.isLoaded(Lang.VI) || asrRegistry.isLoaded(Lang.EN) || asrRegistry.isLoaded(Lang.ZH)
            if (hasAnyModelLoaded) {
                binding.tvLoadingSubtitle.text = getString(R.string.loading_changing_language) + " (${flagLabel(src)} ⇄ ${flagLabel(tgt)})"
            } else {
                binding.tvLoadingSubtitle.text = getString(R.string.loading_subtitle) + " (${flagLabel(src)} ⇄ ${flagLabel(tgt)})"
            }
        }

        fun updateStatus(text: String) {
            runOnUiThread {
                binding.tvLoadingSubtitle.text = text
            }
        }

        fun animateProgress(isSrc: Boolean, targetLevel: Int) {
            runOnUiThread {
                val clip = if (isSrc) {
                    binding.ivSrcFlagFg.drawable as? ClipDrawable
                } else {
                    binding.ivTgtFlagFg.drawable as? ClipDrawable
                } ?: return@runOnUiThread

                val start = if (isSrc) currentSrcLevel else currentTgtLevel
                ValueAnimator.ofInt(start, targetLevel).apply {
                    duration = 350
                    addUpdateListener { animator ->
                        clip.level = animator.animatedValue as Int
                    }
                    start()
                }
                if (isSrc) currentSrcLevel = targetLevel else currentTgtLevel = targetLevel
            }
        }

        val failures = mutableListOf<String>()

        suspend fun loadModel(label: String, verify: () -> Boolean, load: () -> Unit): Boolean {
            currentCoroutineContext().ensureActive()
            val result = runCatching {
                load()
                check(verify()) { "$label did not become ready" }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                Log.e("MainActivity", "Failed to load $label: ${error.message}", error)
                failures += "$label: ${error.message ?: error.javaClass.simpleName}"
            }
            currentCoroutineContext().ensureActive()
            return result.isSuccess
        }

        val srcAsrNeeded = !targetFlow.usesPlaceholderAsr && !asrRegistry.isWarmedUp(src)
        val srcMtNeeded = preloadReversedFlow && !reversedFlow.usesPlaceholderMt && !mt.isWarmedUp(tgt, src)
        val srcTtsNeeded = preloadReversedFlow && canWarmTts(reversedFlow) && !tts.isWarmedUp(src)
        val srcVadNeeded = semanticVadSrc is NamoTurnDetector && !srcVadOk
        val srcSpokenNormNeeded = src == Lang.VI && !srcSpokenNormOk

        val tgtAsrNeeded = preloadReversedFlow && !reversedFlow.usesPlaceholderAsr && !asrRegistry.isWarmedUp(tgt)
        val tgtMtNeeded = !targetFlow.usesPlaceholderMt && !mt.isWarmedUp(src, tgt)
        val tgtTtsNeeded = canWarmTts(targetFlow) && !tts.isWarmedUp(tgt)
        val tgtSpokenNormNeeded = preloadReversedFlow && tgt == Lang.VI && !tgtSpokenNormOk
        val tgtVadNeeded = preloadReversedFlow && semanticVadTgt is NamoTurnDetector && !tgtVadOk

        modelLoadJob = lifecycleScope.launch(Dispatchers.IO) {
            PREVIOUS_MAIN_MODEL_CLEANUP?.join()
            currentCoroutineContext().ensureActive()
            trimResidentModelsForFlow(targetFlow, keepReversed = preloadReversedFlow)
            currentCoroutineContext().ensureActive()

            // 0. Prebuild the mic buffer off the UI thread so the first button-down is instant.
            // May fail if RECORD_AUDIO isn't granted yet; start() rebuilds lazily in that case.
            runCatching { sharedRecorder.prepare() }

            // Current flow first. Overlay remains until reverse flow is also resident because
            // live-session hotswap must never cross a cold model boundary.
            if (srcAsrNeeded) {
                updateStatus("Đang tải nhận dạng giọng nói (${flagLabel(src)})...")
                if (loadModel("ASR $src", { asrRegistry.isWarmedUp(src) }) {
                        asrRegistry.warmUp(src)
                    }
                ) {
                    srcLoaded++
                    animateProgress(isSrc = true, (srcLoaded.toFloat() / srcTotal * 10000).toInt())
                }
            }

            if (tgtMtNeeded) {
                updateStatus("Đang thiết lập bản dịch (${flagLabel(src)} → ${flagLabel(tgt)})...")
                if (loadModel("MT $src->$tgt", { mt.isWarmedUp(src, tgt) }) {
                        mt.warmUp(src, tgt)
                    }
                ) {
                    tgtLoaded++
                    animateProgress(isSrc = false, (tgtLoaded.toFloat() / tgtTotal * 10000).toInt())
                }
            }

            if (srcSpokenNormNeeded) {
                updateStatus("Đang tải chuẩn hóa tiếng Việt...")
                if (loadModel("VI spoken norm", spokenNorm::isReady) {
                        check(spokenNorm.warmUp()) { "warm-up inference failed" }
                    }
                ) {
                    srcLoaded++
                    animateProgress(isSrc = true, (srcLoaded.toFloat() / srcTotal * 10000).toInt())
                }
            }

            if (tgtTtsNeeded) {
                updateStatus("Đang chuẩn bị giọng đọc (${flagLabel(tgt)})...")
                if (loadModel("TTS $tgt", { tts.isWarmedUp(tgt) }) {
                        tts.warmUp(tgt)
                    }
                ) {
                    tgtLoaded++
                    animateProgress(isSrc = false, (tgtLoaded.toFloat() / tgtTotal * 10000).toInt())
                }
            }

            if (srcVadNeeded) {
                updateStatus("Đang cấu hình ngắt câu tự động (${flagLabel(src)})...")
                val detector = semanticVadSrc as NamoTurnDetector
                if (loadModel("VAD $src", {
                        detector.isWarmedUp() && (src != Lang.VI || capuRestorer.isWarmedUp())
                    }) {
                        if (src == Lang.VI) check(capuRestorer.warmUp()) { "CAPU warm-up failed" }
                        check(detector.warmUp()) { "warm-up inference failed" }
                    }
                ) {
                    srcLoaded++
                    animateProgress(isSrc = true, (srcLoaded.toFloat() / srcTotal * 10000).toInt())
                }
            }

            // Reverse flow required by live hotswap.
            if (tgtAsrNeeded) {
                updateStatus("Đang tải nhận dạng giọng nói (${flagLabel(tgt)})...")
                if (loadModel("ASR $tgt", { asrRegistry.isWarmedUp(tgt) }) {
                        asrRegistry.warmUp(tgt)
                    }
                ) {
                    tgtLoaded++
                    animateProgress(isSrc = false, (tgtLoaded.toFloat() / tgtTotal * 10000).toInt())
                }
            }

            if (srcMtNeeded) {
                updateStatus("Đang thiết lập bản dịch (${flagLabel(tgt)} → ${flagLabel(src)})...")
                if (loadModel("MT $tgt->$src", { mt.isWarmedUp(tgt, src) }) {
                        mt.warmUp(tgt, src)
                    }
                ) {
                    srcLoaded++
                    animateProgress(isSrc = true, (srcLoaded.toFloat() / srcTotal * 10000).toInt())
                }
            }

            if (tgtSpokenNormNeeded) {
                updateStatus("Đang tải chuẩn hóa tiếng Việt...")
                if (loadModel("VI spoken norm", spokenNorm::isReady) {
                        check(spokenNorm.warmUp()) { "warm-up inference failed" }
                    }
                ) {
                    tgtLoaded++
                    animateProgress(isSrc = false, (tgtLoaded.toFloat() / tgtTotal * 10000).toInt())
                }
            }

            if (srcTtsNeeded) {
                updateStatus("Đang chuẩn bị giọng đọc (${flagLabel(src)})...")
                if (loadModel("TTS $src", { tts.isWarmedUp(src) }) {
                        tts.warmUp(src)
                    }
                ) {
                    srcLoaded++
                    animateProgress(isSrc = true, (srcLoaded.toFloat() / srcTotal * 10000).toInt())
                }
            }

            if (tgtVadNeeded) {
                updateStatus("Đang cấu hình ngắt câu tự động (${flagLabel(tgt)})...")
                val detector = semanticVadTgt as NamoTurnDetector
                if (loadModel("VAD $tgt", {
                        detector.isWarmedUp() && (tgt != Lang.VI || capuRestorer.isWarmedUp())
                    }) {
                        if (tgt == Lang.VI) check(capuRestorer.warmUp()) { "CAPU warm-up failed" }
                        check(detector.warmUp()) { "warm-up inference failed" }
                    }
                ) {
                    tgtLoaded++
                    animateProgress(isSrc = false, (tgtLoaded.toFloat() / tgtTotal * 10000).toInt())
                }
            }

            val pairReady = failures.isEmpty() &&
                isFlowResident(targetFlow) &&
                (!preloadReversedFlow || isFlowResident(reversedFlow))
            if (pairReady) delay(400)

            withContext(Dispatchers.Main) {
                modelLoadJob = null
                modelsReady = pairReady
                binding.btnMic.isEnabled = pairReady
                binding.btnPtt.isEnabled = pairReady
                if (!pairReady) {
                    binding.loadingOverlay.visibility = View.GONE
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle(R.string.model_load_failed_title)
                        .setMessage(failures.joinToString("\n").ifBlank { getString(R.string.model_load_failed_unknown) })
                        .setPositiveButton(R.string.retry) { _, _ ->
                            loadModelsForFlow(targetFlow, preloadReversed, onComplete)
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    return@withContext
                }
                binding.loadingOverlay.animate()
                    .alpha(0f)
                    .setDuration(400)
                    .withEndAction {
                        binding.loadingOverlay.visibility = View.GONE
                        onComplete()
                    }
                    .start()
            }
        }
    }

    private fun toggleTts() {
        if (ttsEnabled) {
            ttsEnabled = false
            updateTtsIcon()
            lifecycleScope.launch(Dispatchers.IO) { tts.releaseAll() }
            return
        }

        if (interpreterActive || turnActive) stopInterpreterSession()
        ttsEnabled = true
        updateTtsIcon()
        loadModelsForFlow(flow, preloadReversed = true) {
            Log.i("MainActivity", "Bidirectional TTS models restored.")
        }
    }

    /** Headphones toolbar icon: rõ khi bật, mờ khi tắt phát âm thanh. */
    private fun shouldSynthesizeTts(flow: SupportedFlow): Boolean {
        if (!interpreterActive && activeCaptureMode != CaptureMode.PTT) return false
        return canWarmTts(flow)
    }

    // Warmup/keep-resident predicate: same as shouldSynthesizeTts WITHOUT the
    // interpreterActive gate. Startup warmup (loadModelsForFlow in onCreate) runs
    // before any session is live, so gating TTS warmup on interpreterActive made
    // it silently skip — first synth then paid the full engine load (~8s for the
    // EN VITS/xnnpack model). Warmup only needs "tts enabled + voice assets exist".
    private fun canWarmTts(flow: SupportedFlow): Boolean {
        if (!ttsEnabled) return false
        val canSpeak = tts.canWarmUp(flow.tgt)
        if (!canSpeak) {
            Log.w("MainActivity", "TTS synthesis skipped for ${flow.src}->${flow.tgt}: missing voice assets for ${flow.tgt}")
        }
        return canSpeak
    }

    private fun isCurrentCapture(captureGeneration: Int): Boolean =
        captureGeneration != 0 && activeCaptureGeneration == captureGeneration

    private fun isFlowResident(residentFlow: SupportedFlow): Boolean {
        val src = residentFlow.src
        val tgt = residentFlow.tgt
        val srcVad = semanticTurnDetectorFor(src)
        return (residentFlow.usesPlaceholderAsr || asrRegistry.isWarmedUp(src)) &&
            (residentFlow.usesPlaceholderMt || mt.isWarmedUp(src, tgt)) &&
            (!canWarmTts(residentFlow) || tts.isWarmedUp(tgt)) &&
            (srcVad !is NamoTurnDetector || srcVad.isWarmedUp()) &&
            (src != Lang.VI || capuRestorer.isWarmedUp()) &&
            (src != Lang.VI || spokenNorm.isReady())
    }

    private fun updateTtsIcon() {
        ttsItem?.icon?.mutate()?.alpha = if (ttsEnabled) 255 else 90
    }

    private fun languageNameOf(lang: Lang): String = when (lang) {
        Lang.VI -> getString(R.string.asr_lang_vi)
        Lang.EN -> getString(R.string.asr_lang_en)
        Lang.ZH -> getString(R.string.asr_lang_zh)
    }

    private fun updateLangButtons() {
        binding.btnSrcLang.icon = ContextCompat.getDrawable(this, flagDrawableOf(flow.src))
        binding.btnSrcLang.iconTint = null
        binding.btnSrcLang.text = "${languageNameOf(flow.src)} ▾"

        binding.btnTgtLang.icon = ContextCompat.getDrawable(this, flagDrawableOf(flow.tgt))
        binding.btnTgtLang.iconTint = null
        binding.btnTgtLang.text = "${languageNameOf(flow.tgt)} ▾"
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

    private fun warmUpTtsInBackground() {
        lifecycleScope.launch(Dispatchers.IO) {
            for (lang in listOf(Lang.VI, Lang.EN, Lang.ZH)) {
                if (!tts.canWarmUp(lang)) {
                    Log.w("MainActivity", "TTS warm-up skipped for $lang: model assets are not available")
                    continue
                }
                runCatching {
                    tts.warmUp(lang)
                }.onFailure { err ->
                    Log.w("MainActivity", "TTS warm-up skipped for $lang: ${err.message}", err)
                }
            }
        }
    }

    /** Prime MT (copy model + tạo OrtSession + 1 lượt dịch mồi) cho các flow MT thật. */
    private fun warmUpMtInBackground() {
        lifecycleScope.launch(Dispatchers.IO) {
            for (f in SupportedFlow.entries.filter { !it.usesPlaceholderMt }) {
                if (!mt.canWarmUp(f.src, f.tgt)) {
                    Log.w("MainActivity", "MT warm-up skipped for ${f.src}->${f.tgt}: model assets are not available")
                    continue
                }
                runCatching { mt.warmUp(f.src, f.tgt) }
                    .onFailure { err ->
                        Log.w("MainActivity", "MT warm-up skipped for ${f.src}->${f.tgt}: ${err.message}", err)
                    }
            }
        }
    }

    private fun warmUpTurnDetectorInBackground() {
        lifecycleScope.launch(Dispatchers.IO) {
            if (!viTurnDetector.isAvailable()) {
                Log.w("MainActivity", "Turn detector warm-up skipped: VI model asset is not available")
                return@launch
            }
            runCatching { viTurnDetector.warmUp() }
                .onFailure { err -> Log.w("MainActivity", "Turn detector warm-up skipped: ${err.message}", err) }
        }
    }

    private fun trimResidentModelsForFlow(
        targetFlow: SupportedFlow,
        keepReversed: Boolean = false
    ) {
        val reversedFlow = targetFlow.reversed()
        val keepFlows = if (keepReversed) listOf(targetFlow, reversedFlow) else listOf(targetFlow)

        val keepAsr = keepFlows.map { it.src }.toSet()
        val keepTts = keepFlows
            .filter { canWarmTts(it) }
            .map { it.tgt }
            .toSet()

        asrRegistry.releaseExcept(keepAsr)
        mt.releaseExcept(keepFlows)
        tts.releaseExcept(keepTts)
        val keepSources = keepFlows.map { it.src }.toSet()
        releaseTurnDetectorsExcept(keepSources)
        if (Lang.VI !in keepSources) {
            spokenNorm.close()
            capuRestorer.release()
        }
        // NOTE: real native reclaim comes from the released sessions closing their (now arena-disabled)
        // ORT allocations back to the OS — see OrtSessionOptionsFactory. This gc() only nudges the JVM
        // to run finalizers that close the native handles sooner; it does not itself free native arenas.
        Runtime.getRuntime().gc()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Keep bidirectional hotswap resident for normal backgrounding. Under real background
        // pressure, trim off-main; onResume reloads both directions before enabling capture.
        if (isMicReleased && level >= TRIM_MEMORY_BACKGROUND &&
            memoryTrimJob?.isActive != true && siteTransitionJob?.isActive != true
        ) {
            modelsReady = false
            binding.btnMic.isEnabled = false
            binding.btnPtt.isEnabled = false
            val activeLoad = modelLoadJob
            activeLoad?.cancel()
            memoryTrimJob = MODEL_CLEANUP_SCOPE.launch {
                activeLoad?.join()
                runCatching { trimResidentModelsForFlow(flow) }
                withContext(Dispatchers.Main) {
                    modelLoadJob = null
                    memoryTrimJob = null
                    if (!isDestroyed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        !isSiteSessionActive()
                    ) {
                        loadModelsForFlow(flow, preloadReversed = true) {
                            Log.i("MainActivity", "Bidirectional models restored after memory trim.")
                        }
                    }
                }
            }
        }
    }

    private fun semanticTurnDetectorFor(lang: Lang): SemanticTurnDetector? = when (lang) {
        Lang.VI -> viTurnDetector
        Lang.ZH -> zhTurnDetector
        Lang.EN -> enTurnDetector
    }

    /** Free every turn-detector ONNX session except [keep]'s (each ~130MB). No-op on unloaded ones. */
    private fun releaseTurnDetectorsExcept(keep: Set<Lang>) {
        listOf(Lang.VI, Lang.EN, Lang.ZH)
            .filter { it !in keep }
            .forEach { (semanticTurnDetectorFor(it) as? NamoTurnDetector)?.release() }
    }

    private fun warnIfPlaceholderFlow(selectedFlow: SupportedFlow) {
        if (selectedFlow.usesPlaceholderAsr || selectedFlow.usesPlaceholderMt) {
            Log.w(
                "MainActivity",
                "Selected flow $selectedFlow uses placeholder: " +
                    "placeholderAsr=${selectedFlow.usesPlaceholderAsr} " +
                    "placeholderMt=${selectedFlow.usesPlaceholderMt}",
            )
            toast(getString(R.string.placeholder_flow_notice))
        }
    }

    // ---- Mic / pipeline ----

    private fun ensureModelsReady(): Boolean {
        val pairReady = modelsReady &&
            isFlowResident(flow) &&
            isFlowResident(flow.reversed())
        if (pairReady) return true

        modelsReady = false
        binding.btnMic.isEnabled = false
        binding.btnPtt.isEnabled = false
        if (modelLoadJob?.isActive != true) {
            loadModelsForFlow(flow, preloadReversed = true) {
                Log.i("MainActivity", "Bidirectional models restored and ready.")
            }
        }
        toast(getString(R.string.reverse_loading))
        return false
    }

    private fun startInterpreterSession() {
        if (!ensureModelsReady()) return
        interpreterActive = true
        activeCaptureMode = CaptureMode.LIVE
        echoCanceller.setEnabled(SOFTWARE_AEC_ENABLED)
        echoCanceller.start()
        Log.i("Metrics", "AEC enabled=$SOFTWARE_AEC_ENABLED available=${echoCanceller.isAvailable()}")
        bargeInConsecutiveChunks = 0
        bargeInRearmAtMs = 0L
        DebugBus.addWorkflow("session:start", "${flow.src}->${flow.tgt}")
        binding.btnMic.setImageResource(R.drawable.ic_pause)
        startRecording()
    }

    /**
     * Push-to-talk down: capture with the same streaming ASR -> MT -> TTS path as Live, but
     * without software AEC. TTS is synthesized while held and buffered; playback starts on UP.
     */
    private fun startPtt() {
        if (interpreterActive || turnActive || pttHeld) return
        if (!ensureModelsReady()) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        pttHeld = true
        activeCaptureMode = CaptureMode.PTT
        echoCanceller.setEnabled(false)
        echoCanceller.clearFarEnd()
        bargeInConsecutiveChunks = 0
        bargeInRearmAtMs = 0L
        DebugBus.addWorkflow("ptt:down", "${flow.src}->${flow.tgt}")
        startRecording()
    }

    /** Push-to-talk up: stop the mic and release buffered TTS playback. */
    private fun stopPtt() {
        if (!pttHeld) return
        pttHeld = false
        DebugBus.addWorkflow("ptt:up", "turnActive=$turnActive")
        recorder?.requestStop()
        deferredSink.release()
        echoCanceller.clearFarEnd()
        if (turnActive) setMicProcessing() else setMicRecording(false)
    }

    private fun stopInterpreterSession() {
        interpreterActive = false
        activeCaptureGeneration = 0
        suppressMicUntilMs = 0L
        playbackEchoUntilMs = 0L
        bargeInConsecutiveChunks = 0
        bargeInRearmAtMs = 0L
        echoCanceller.clearFarEnd()
        DebugBus.addWorkflow("session:stop", "turnActive=$turnActive")
        activeCaptureMode = CaptureMode.LIVE
        activeInterpreterCapture?.let { capture ->
            capture.session.discard()
            capture.segmentChannel.close()
            capture.session.release()
        }
        activeInterpreterCapture = null
        currentStreamingSession = null
        recorder?.requestStop()
        deferredSink.cancelCurrentSegment()
        player.interruptPlayback()
        runOnUiThread { clearLiveAsr() }
        if (turnActive) {
            setMicProcessing()
        } else {
            setMicRecording(false)
        }
    }

    private fun createActiveInterpreterCapture(
        selectedFlow: SupportedFlow,
        captureGeneration: Int,
    ): ActiveInterpreterCapture {
        val src = selectedFlow.src
        val transcriptCache = StreamingTranscriptCache(
            File(cacheDir, "main_asr_streaming").also { it.mkdirs() },
            "streaming.log",
        )
        val segmentChannel = Channel<PendingAsrSegment>(Channel.UNLIMITED)
        val session = StreamingAsrSession(
            lang = src,
            registry = asrRegistry,
            transcriptCache = transcriptCache,
            turnDetector = semanticTurnDetectorFor(src),
            onEvent = { event ->
                if (isCurrentCapture(captureGeneration)) {
                    handleStreamingAsrEvent(event, segmentChannel)
                }
            },
        )
        val consumer = lifecycleScope.launch(Dispatchers.Default) {
            for (segment in segmentChannel) {
                if (!isCurrentCapture(captureGeneration)) continue
                DebugBus.addWorkflow("mt_tts:start", "seg=${segment.index} text=${segment.text}")
                runCatching {
                    val m = segment.metrics
                    incrementalOrchestratorFor(captureGeneration)
                        .runFromAsr(
                            AsrResult(
                                text = segment.text,
                                lang = src,
                                latencyMs = m?.computeMs ?: 0L,
                                audioMs = m?.audioMs ?: 0L,
                                finalizeLatencyMs = m?.finalizeLatencyMs ?: 0L,
                            ),
                            selectedFlow,
                        )
                }.onSuccess { turn ->
                    if (!isCurrentCapture(captureGeneration)) return@onSuccess
                    DebugBus.addTurn(turn)
                    runOnUiThread {
                        if (!isCurrentCapture(captureGeneration)) return@runOnUiThread
                        // Append every finalized segment as its own paragraph (stacked
                        // history) instead of replacing the display with the latest one.
                        val text = turn.tgtText.trim()
                        if (text.isNotEmpty()) {
                            transcriptHistory.add(text)
                            // Bound marathon sessions: drop oldest paragraphs past the cap so the
                            // joined display string can't grow unbounded over many turns.
                            while (transcriptHistory.size > MAX_TRANSCRIPT_HISTORY) {
                                transcriptHistory.removeAt(0)
                            }
                            DebugBus.addWorkflow("ui:translation", "seg=${segment.index} text=${turn.tgtText}")
                            showFinalTranslation()
                        }
                    }
                }.onFailure { e ->
                    if (!isCurrentCapture(captureGeneration)) return@onFailure
                    Log.e("MainActivity", "incremental MT+TTS fail", e)
                    DebugBus.addWorkflow("mt_tts:error", "seg=${segment.index} ${e.message ?: ""}")
                    runOnUiThread { toast(getString(R.string.pipeline_error, e.message ?: "")) }
                }
            }
        }
        return ActiveInterpreterCapture(
            generation = captureGeneration,
            flow = selectedFlow,
            session = session,
            segmentChannel = segmentChannel,
            consumer = consumer,
        )
    }

    private fun startRecording() {
        if (turnActive) return
        turnActive = true
        val captureGeneration = ++nextCaptureGeneration
        activeCaptureGeneration = captureGeneration
        val selectedFlow = flow
        DebugBus.addWorkflow("capture:prepare", "${selectedFlow.src}->${selectedFlow.tgt}")
        if (selectedFlow.usesPlaceholderAsr) {
            setMicRecording(true)
            warnIfPlaceholderFlow(selectedFlow)
            runPlaceholderFlow(selectedFlow)
            activeCaptureGeneration = 0
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            turnActive = false
            activeCaptureGeneration = 0
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        setMicRecording(true)
        warnIfPlaceholderFlow(selectedFlow)

        // Reset tracking lists and mic release state.
        // transcriptHistory is intentionally NOT cleared here: it accumulates across
        // mic presses for the whole session (cleared only on direction change/reset).
        finalizedAsrSegments.clear()
        isMicReleased = false
        latestReleasedSegmentIndex = -1
        suppressMicUntilMs = 0L
        playbackEchoUntilMs = 0L
        bargeInConsecutiveChunks = 0
        bargeInRearmAtMs = 0L
        echoCanceller.clearFarEnd()

        // Silence detection setup
        lastVoiceTimeMs = System.currentTimeMillis()
        hasHeardVoice = false

        // UI setup when recording starts: keep prior session transcript on screen
        // if there is one, otherwise reset to the empty/idle display.
        if (transcriptHistory.isNotEmpty()) {
            showFinalTranslation()
        } else {
            clearTranslationDisplay()
            binding.tvMainDisplay.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            binding.tvMainDisplay.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
            binding.tvMainDisplay.alpha = 1f
            binding.tvMainDisplay.scaleX = 1f
            binding.tvMainDisplay.scaleY = 1f
        }

        val rec = sharedRecorder
        // Mark intent now on the UI thread so a fast button-up wins the race with the
        // background start() below. The expensive AudioRecord build is reused, not re-allocated.
        rec.arm()
        deferredSink.reset()
        val initialCapture = createActiveInterpreterCapture(selectedFlow, captureGeneration)
        activeInterpreterCapture = initialCapture
        currentStreamingSession = initialCapture.session
        recorder = rec
        // Vòng đọc mic chạy nền; UP -> requestStop() (thoát vòng) + deferredSink.release() (phát).
        lifecycleScope.launch {
            val asrResult = runCatching {
                withContext(Dispatchers.IO) {
                    var readStarted = false
                    try {
                        rec.start() // startRecording off the UI thread; cheap since the recorder is prebuilt
                        activeInterpreterCapture?.session?.prepare()
                        readStarted = true
                        DebugBus.addWorkflow("capture:start", "sampleRate=${rec.sampleRate}")
                        rec.readUntilStopped(
                            onChunk = onChunk@ { chunk ->
                                val now = System.currentTimeMillis()
                                val processed = processMicChunkForAsr(chunk, rec.sampleRate, now) ?: return@onChunk

                                val capture = activeInterpreterCapture ?: return@onChunk
                                if (!isCurrentCapture(capture.generation)) return@onChunk
                                capture.session.acceptPcm(processed, rec.sampleRate)
                                updateMicLevel(processed)

                                val level = MicLevelMeter.levelFromPcm(processed)
                                handleBargeIn(level, now)
                                if (level > 0.08f) { // voice threshold
                                    lastVoiceTimeMs = now
                                    hasHeardVoice = true
                                }

                                // Turn boundaries come from StreamingAsrSession/semantic VAD final
                                // events. Keep the recorder alive, but drop chunks while TTS plays
                                // so speaker output cannot be transcribed as the next user turn.
                            },
                            collectFinalAudio = false,
                        )
                        val capture = activeInterpreterCapture
                        if (capture != null && isCurrentCapture(capture.generation)) {
                            capture.session.finish()
                        } else {
                            AsrResult("", selectedFlow.src, latencyMs = 0)
                        }
                    } finally {
                        if (!readStarted) {
                            rec.requestStop()
                            rec.readUntilStopped(onChunk = null, collectFinalAudio = false)
                        }
                    }
                }
            }
            val captureToClose = activeInterpreterCapture
            val canOwnCleanup = recorder === rec || activeCaptureGeneration == 0
            DebugBus.addWorkflow("capture:stop", "interpreterActive=$interpreterActive")
            runOnUiThread {
                if (canOwnCleanup) setMicProcessing()
            }
            // finish() đã đẩy segment đuôi vào kênh; đóng kênh -> consumer synth nốt -> join
            // -> stop track (phát nốt). Giữ activeCaptureGeneration tới sau join để segment
            // cuối không bị capture guard coi là stale và bỏ TTS.
            captureToClose?.segmentChannel?.close()
            captureToClose?.consumer?.join()
            if (canOwnCleanup) {
                deferredSink.finishPlayback()
                recorder = null
                activeInterpreterCapture = null
                currentStreamingSession = null
                turnActive = false
                activeCaptureGeneration = 0
            }
            DebugBus.addWorkflow("playback:finish", "interpreterActive=$interpreterActive")
            asrResult.onSuccess { result ->
                Log.i("Metrics", "MainActivity push-to-talk complete asrLatency=${result.latencyMs}ms")
            }.onFailure { e ->
                Log.e("MainActivity", "streaming ASR fail", e)
                toast(getString(R.string.pipeline_error, e.message ?: ""))
            }
            runOnUiThread {
                if (canOwnCleanup) {
                    setMicRecording(false)
                    activeCaptureMode = null
                }
            }
        }
    }

    private fun releaseCurrentPlaybackSegment(segmentIndex: Int) {
        if (isMicReleased && latestReleasedSegmentIndex == segmentIndex) return
        latestReleasedSegmentIndex = segmentIndex
        isMicReleased = true
        // Do NOT wipe the display here: the transcript stays on screen and the next
        // finalized segment appends a new paragraph below the existing history.
        DebugBus.addWorkflow("playback:release", "seg=$segmentIndex")
        deferredSink.release()
        bargeInRearmAtMs = System.currentTimeMillis() + BARGE_IN_REARM_MS
    }

    private fun beginNextBufferedSegment() {
        isMicReleased = false
        finalizedAsrSegments.clear()
        DebugBus.addWorkflow("capture:next_segment", "listening after playback guard")
    }

    private fun processMicChunkForAsr(chunk: ShortArray, sampleRate: Int, nowMs: Long): ShortArray? {
        if (!SOFTWARE_AEC_ENABLED) {
            return if (shouldDropMicChunkForPlayback(nowMs)) null else chunk
        }
        val headphones = isOutputRoutedToHeadphones()
        // No AEC engine on a speaker route: keep the safe fallback — drop mic while TTS plays.
        if (!headphones && !echoCanceller.isAvailable()) {
            return if (shouldDropMicChunkForPlayback(nowMs)) null else chunk
        }
        // Run AEC on EVERY speaker-route chunk, not only inside the playback window. WebRTC AEC3
        // keeps an adaptive echo filter that must stay converged; feeding it only during playback
        // makes it re-converge from scratch at each segment start (TTS restarts per ASR-final).
        // Kept running for the TAIL gate below (post-stop reverb) and so the filter stays hot.
        val cleaned = if (!headphones && echoCanceller.isAvailable()) {
            echoCanceller.setStreamDelayMs(player.estimatedOutputLatencyMs())
            echoCanceller.process(chunk, sampleRate)
        } else {
            chunk
        }
        // Arm the echo window while the speaker is (or just was) producing sound. player.isPlaying()
        // is the truth signal: the far-end is fed AHEAD of the actual speaker output (at AudioTrack
        // write time), so echoCanceller.isActive() can lapse before the audio finishes leaving the
        // speaker. OR them, then hold the window AEC_TAIL_HANGOVER_MS past stop for the reverb tail.
        val speakerPlaying = player.isPlaying() || echoCanceller.isActive()
        if (speakerPlaying) {
            playbackEchoUntilMs = nowMs + AEC_TAIL_HANGOVER_MS
        }

        // Headphones: sound goes to the ears, not back into the mic -> no acoustic echo path.
        // Keep full talk-over; never gate.
        if (headphones) return cleaned

        // Speaker route, TTS actively playing. Measured: AEC3 on this hardware leaves a post-AEC
        // residual (~0.03-0.30 linear rms) that is indistinguishable BY LEVEL from real speech, so
        // a double-talk gate cannot separate echo from a talk-over while the speaker is live. And
        // barge-in is disabled, so a talk-over can't interrupt TTS anyway — it would only queue as
        // the next turn. So drop the mic outright while playing: ASR never sees the echo -> no
        // feedback loop. The user speaks after each (short) TTS segment finishes.
        if (speakerPlaying) {
            if (nowMs - lastAecGateLogMs >= AEC_GATE_LOG_INTERVAL_MS) {
                lastAecGateLogMs = nowMs
                Log.i("Metrics", "AEC drop: speaker playing")
            }
            return null
        }

        // Tail window after the speaker stops: trailing buffered audio + room reverb. Here the AEC
        // residual collapses (measured 0.005-0.017), so the LINEAR-rms gate (not the perceptual
        // sqrt*GAIN meter, which lifts echo residual into the pass band) cleanly drops echo while
        // letting a genuine talk-over (>= AEC_DOUBLE_TALK_RMS) through.
        if (nowMs < playbackEchoUntilMs) {
            val residual = MicLevelMeter.rmsFromPcm(cleaned)
            if (nowMs - lastAecGateLogMs >= AEC_GATE_LOG_INTERVAL_MS) {
                lastAecGateLogMs = nowMs
                Log.i(
                    "Metrics",
                    "AEC tail gate rms=$residual pass=${residual >= AEC_DOUBLE_TALK_RMS}",
                )
            }
            if (residual < AEC_DOUBLE_TALK_RMS) return null
        }
        return cleaned
    }

    private fun isPlaybackBargeInWindow(nowMs: Long): Boolean =
        nowMs >= bargeInRearmAtMs && (echoCanceller.isActive() || player.isPlaying())

    private fun handleBargeIn(level: Float, nowMs: Long) {
        if (!BARGE_IN_ENABLED) {
            bargeInConsecutiveChunks = 0
            return
        }
        val headphones = isOutputRoutedToHeadphones()
        if (!SOFTWARE_AEC_ENABLED ||
            (!echoCanceller.isAvailable() && !headphones) ||
            !isPlaybackBargeInWindow(nowMs)
        ) {
            bargeInConsecutiveChunks = 0
            return
        }
        if (nowMs < bargeInRearmAtMs) return
        if (level < BARGE_IN_LEVEL) {
            bargeInConsecutiveChunks = 0
            return
        }
        bargeInConsecutiveChunks += 1
        if (bargeInConsecutiveChunks < BARGE_IN_CONSECUTIVE_CHUNKS) return

        DebugBus.addWorkflow("barge_in:interrupt", "level=$level")
        deferredSink.cancelCurrentSegment()
        player.interruptPlayback()
        echoCanceller.clearFarEnd()
        bargeInConsecutiveChunks = 0
        bargeInRearmAtMs = nowMs + BARGE_IN_REARM_MS
    }

    private fun isOutputRoutedToHeadphones(): Boolean {
        val manager = getSystemService(AudioManager::class.java) ?: return false
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
            device.isSink && when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        }
    }

    private fun requestBluetoothAudioPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = getSharedPreferences(AUDIO_PERMISSION_PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(BLUETOOTH_PERMISSION_ASKED, false)) return
        prefs.edit().putBoolean(BLUETOOTH_PERMISSION_ASKED, true).apply()
        bluetoothAudioPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }

    private fun shouldDropMicChunkForPlayback(nowMs: Long): Boolean {
        if (player.isPlaying()) {
            suppressMicUntilMs = nowMs + PLAYBACK_ECHO_HANGOVER_MS
            return true
        }
        return nowMs < suppressMicUntilMs
    }

    private fun clearTranslationDisplay() {
        binding.tvIdlePrompt.visibility = View.GONE
        binding.tvMainDisplay.visibility = View.GONE
        binding.tvMainDisplay.text = ""
    }

    private fun stopAndProcess() {
        recorder?.requestStop()
        // Mở cổng phát: phát ngay phần TTS đã buffer trong lúc giữ nút; đuôi synth stream live.
        deferredSink.release()

        isMicReleased = true
        runOnUiThread {
            if (transcriptHistory.isNotEmpty()) {
                showFinalTranslation()
            } else {
                clearTranslationDisplay()
            }
        }
    }

    private fun runPlaceholderFlow(selectedFlow: SupportedFlow) {
        setMicProcessing()
        isMicReleased = true
        finalizedAsrSegments.clear()
        lifecycleScope.launch {
            runCatching {
                orchestrator.runFromAsr(
                    AsrResult("", selectedFlow.src, latencyMs = 0),
                    selectedFlow,
                )
            }.onSuccess { turn ->
                DebugBus.addTurn(turn)
                runOnUiThread {
                    val text = turn.tgtText.trim()
                    if (text.isNotEmpty()) {
                        transcriptHistory.add(text)
                        showFinalTranslation()
                    }
                }
            }.onFailure { e ->
                Log.e("MainActivity", "placeholder pipeline fail", e)
                toast(getString(R.string.pipeline_error, e.message ?: ""))
            }
            setMicRecording(false)
        }
    }

    private fun handleStreamingAsrEvent(event: StreamingAsrEvent, segmentChannel: Channel<PendingAsrSegment>) {
        DebugBus.addAsrEvent(event.segmentIndex, event.isFinal, event.reason, event.text)
        if (event.text.isNotBlank()) {
            lastVoiceTimeMs = System.currentTimeMillis()
            hasHeardVoice = true
        }
        if (event.isFinal) {
            Log.i("Metrics", "MainActivity ASR final segment=${event.segmentIndex} reason=${event.reason} text=${event.text}")
            DebugBus.addWorkflow(
                "asr:final",
                "seg=${event.segmentIndex} reason=${event.reason} text=${event.text}",
            )
            // Segment đã CHỐT -> flush qua MT: chỉ khôi phục HOA, KHÔNG thêm dấu câu (dấu
            // nguồn không tới TTS; TTS stream theo dấu MT output). Off UI thread.
            val casedText = restoreCaseIfVi(event.lang, event.text)
            // Mỗi segment chốt -> đẩy thẳng cho consumer MT+TTS (granularity = per raw segment).
            val mtBase = event.mtSignal?.text ?: event.text
            val text = (if (mtBase == event.text) casedText else restoreCaseIfVi(event.lang, mtBase)).trim()
            if (text.isNotEmpty()) {
                Log.i("Metrics", "MainActivity ASR->MT segment=${event.segmentIndex} text=$text")
            }
            // Queue MT+TTS synchronously. PTT tail finals can arrive during recorder shutdown;
            // posting this send to the UI thread races with segmentChannel.close().
            if (turnActive) {
                if (activeCaptureMode == CaptureMode.LIVE) {
                    Log.i("MainActivity", "ASR final reached. Releasing playback for segment=${event.segmentIndex}.")
                    releaseCurrentPlaybackSegment(event.segmentIndex)
                } else {
                    Log.i("MainActivity", "ASR final reached. Buffering PTT playback for segment=${event.segmentIndex}.")
                }
                if (text.isNotEmpty()) {
                    DebugBus.addWorkflow("mt_tts:queue", "seg=${event.segmentIndex} text=$text")
                    segmentChannel.trySend(PendingAsrSegment(event.segmentIndex, text, event.metrics))
                }
            }
            runOnUiThread {
                // Segment finalized -> its raw words are done; the translated text takes over the screen.
                clearLiveAsr()
            }
        } else {
            Log.i("Metrics", "MainActivity ASR partial segment=${event.segmentIndex} text=${event.text}")
            // Pure raw streaming words on screen (source language), live while speaking.
            val partial = event.text
            runOnUiThread { showLiveAsr(partial) }
            if (isMicReleased) {
                beginNextBufferedSegment()
            }
        }
    }

    // ---- Mic FAB visual state ----

    /** idle: nền trắng + icon tối; recording: nền xanh + icon trắng. */
    private fun setMicRecording(recording: Boolean) {
        if (!recording) turnActive = false
        val mode = activeCaptureMode ?: if (interpreterActive) CaptureMode.LIVE else null
        val liveRecording = recording && mode == CaptureMode.LIVE
        val pttRecording = recording && mode == CaptureMode.PTT

        binding.btnMic.isEnabled = modelsReady
        binding.btnMic.alpha = 1f
        binding.btnMic.scaleX = 1f
        binding.btnMic.scaleY = 1f
        binding.btnMic.setImageResource(if (interpreterActive || liveRecording) R.drawable.ic_pause else R.drawable.ic_conversation)
        val liveBg = if (liveRecording) R.color.mic_recording else R.color.mic_button
        val liveIcon = if (liveRecording) R.color.text_primary else R.color.bg_primary
        binding.btnMic.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, liveBg))
        binding.btnMic.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, liveIcon))

        binding.btnPtt.isEnabled = modelsReady && (!interpreterActive || !recording)
        binding.btnPtt.alpha = 1f
        binding.btnPtt.scaleX = if (pttRecording) 1.08f else 1f
        binding.btnPtt.scaleY = if (pttRecording) 1.08f else 1f
        binding.btnPtt.setImageResource(if (pttRecording) R.drawable.ic_pause else R.drawable.ic_mic)
        val pttBg = if (pttRecording) R.color.mic_recording else R.color.mic_button
        val pttIcon = if (pttRecording) R.color.text_primary else R.color.bg_primary
        binding.btnPtt.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, pttBg))
        binding.btnPtt.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, pttIcon))

        glowAnimator?.cancel()
        glowAnimator = null
        if (liveRecording) {
            // Button glow ring
            binding.vMicGlow.visibility = View.VISIBLE
            binding.vMicGlow.alpha = 0.8f
            binding.vMicGlow.scaleX = 1.0f
            binding.vMicGlow.scaleY = 1.0f
            glowAnimator = android.animation.ObjectAnimator.ofFloat(binding.vMicGlow, "rotation", 0f, 360f).apply {
                duration = 4000L
                repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                start()
            }
            
            // Large bottom neon glow
            binding.vBottomGlow.visibility = View.VISIBLE
            binding.vBottomGlow.alpha = 0.0f
            binding.vBottomGlow.translationY = 0f
            binding.vBottomGlow.scaleX = 1.0f
            binding.vBottomGlow.scaleY = 1.0f
            binding.vBottomGlow.animate()
                .alpha(0.7f)
                .translationY(0f)
                .setDuration(400L)
                .start()
        } else if (pttRecording) {
            binding.vMicGlow.animate()
                .scaleX(0f)
                .scaleY(0f)
                .alpha(0f)
                .setDuration(200L)
                .withEndAction { binding.vMicGlow.visibility = View.INVISIBLE }
                .start()

            binding.vBottomGlow.visibility = View.VISIBLE
            binding.vBottomGlow.alpha = 0.0f
            binding.vBottomGlow.translationY = 0f
            binding.vBottomGlow.scaleX = 1.0f
            binding.vBottomGlow.scaleY = 1.0f
            binding.vBottomGlow.animate()
                .alpha(0.7f)
                .translationY(0f)
                .setDuration(400L)
                .start()
        } else {
            resetMicLevel()
            
            // Button glow ring fade out
            binding.vMicGlow.animate()
                .scaleX(0f)
                .scaleY(0f)
                .alpha(0f)
                .setDuration(200L)
                .withEndAction { binding.vMicGlow.visibility = View.INVISIBLE }
                .start()
                
            // Large bottom neon glow fade out
            binding.vBottomGlow.animate()
                .alpha(0f)
                .translationY(0f)
                .setDuration(300L)
                .withEndAction { binding.vBottomGlow.visibility = View.INVISIBLE }
                .start()
        }
    }

    /** processing: khoá FAB + mờ để chặn lượt mới khi pipeline chạy. */
    private fun setMicProcessing() {
        if (!modelsReady) {
            binding.btnMic.isEnabled = false
            binding.btnPtt.isEnabled = false
            binding.btnMic.alpha = 0.5f
            binding.btnPtt.alpha = 0.5f
            resetMicLevel()
            return
        }
        val mode = activeCaptureMode ?: if (interpreterActive) CaptureMode.LIVE else null
        if (mode == CaptureMode.PTT) {
            binding.btnMic.isEnabled = true
            binding.btnMic.alpha = 1f
            binding.btnMic.scaleX = 1f
            binding.btnMic.scaleY = 1f
            binding.btnMic.setImageResource(R.drawable.ic_conversation)
            binding.btnMic.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.mic_button))
            binding.btnMic.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_primary))

            binding.btnPtt.isEnabled = false
            binding.btnPtt.alpha = 0.5f
            binding.btnPtt.setImageResource(R.drawable.ic_mic)
            binding.btnPtt.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.mic_button))
            binding.btnPtt.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bg_primary))
        } else if (!interpreterActive) {
            binding.btnMic.isEnabled = false
            binding.btnMic.alpha = 0.5f
        } else {
            binding.btnMic.isEnabled = true
            binding.btnMic.alpha = 1.0f
        }
        if (mode != CaptureMode.PTT) {
            binding.btnMic.setImageResource(if (interpreterActive) R.drawable.ic_pause else R.drawable.ic_conversation)
        }
        resetMicLevel()
        
        glowAnimator?.cancel()
        glowAnimator = null
        binding.vMicGlow.animate()
            .scaleX(0f)
            .scaleY(0f)
            .alpha(0f)
            .setDuration(200L)
            .withEndAction { binding.vMicGlow.visibility = View.INVISIBLE }
            .start()
            
        binding.vBottomGlow.animate()
            .alpha(0f)
            .translationY(0f)
            .setDuration(300L)
            .withEndAction { binding.vBottomGlow.visibility = View.INVISIBLE }
            .start()
    }

    private fun updateMicLevel(chunk: ShortArray) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastMicLevelUiMs < MIC_LEVEL_UI_INTERVAL_MS) return
        lastMicLevelUiMs = now

        val level = MicLevelMeter.levelFromPcm(chunk)
        // Exponential moving average to smooth spikes and rapid drops, making animations fluid
        smoothedMicLevel = smoothedMicLevel * 0.8f + level * 0.2f

        val scale = 1f + (smoothedMicLevel * MIC_LEVEL_SCALE_RANGE)
        val glowScale = 1f + (smoothedMicLevel * MIC_LEVEL_SCALE_RANGE * 2.2f)
        val glowAlpha = 0.5f + (smoothedMicLevel * 0.5f)
        
        val bottomGlowAlpha = 0.7f + (smoothedMicLevel * 0.3f)
        // Scale Y up to 1.8x from the fixed bottom pivot for immersive height
        val bottomGlowScaleY = 1.0f + (smoothedMicLevel * 0.8f)
        val bottomGlowScaleX = 1.0f + (smoothedMicLevel * 0.1f)
        
        runOnUiThread {
            val activeButton = if (activeCaptureMode == CaptureMode.PTT) binding.btnPtt else binding.btnMic
            activeButton.animate()
                .scaleX(scale)
                .scaleY(scale)
                .setDuration(MIC_LEVEL_ANIMATION_MS)
                .start()

            if (activeCaptureMode != CaptureMode.PTT) {
                binding.vMicGlow.animate()
                    .scaleX(glowScale)
                    .scaleY(glowScale)
                    .alpha(glowAlpha)
                    .setDuration(MIC_LEVEL_ANIMATION_MS)
                    .start()
            }
                
            binding.vBottomGlow.animate()
                .translationY(0f)
                .alpha(bottomGlowAlpha)
                .scaleX(bottomGlowScaleX)
                .scaleY(bottomGlowScaleY)
                .setDuration(MIC_LEVEL_ANIMATION_MS)
                .start()
        }
    }

    private fun resetMicLevel() {
        lastMicLevelUiMs = 0L
        smoothedMicLevel = 0f
        binding.btnMic.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(MIC_LEVEL_ANIMATION_MS)
            .start()

        binding.btnPtt.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(MIC_LEVEL_ANIMATION_MS)
            .start()

        binding.vBottomGlow.animate()
            .translationY(0f)
            .scaleX(1.0f)
            .scaleY(1.0f)
            .setDuration(MIC_LEVEL_ANIMATION_MS)
            .start()
    }

    // ---- Empty state ----



    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        // Max stacked translated paragraphs retained for the on-screen transcript (marathon-session cap).
        private const val MAX_TRANSCRIPT_HISTORY = 100
        private const val MIC_LEVEL_UI_INTERVAL_MS = 50L
        private const val MIC_LEVEL_ANIMATION_MS = 70L
        private const val MIC_LEVEL_SCALE_RANGE = 0.65f
        private const val PLAYBACK_ECHO_HANGOVER_MS = 350L
        private const val SOFTWARE_AEC_ENABLED = true
        // Post-AEC LINEAR rms (MicLevelMeter.rmsFromPcm: NOT the perceptual meter) the user's
        // voice must exceed to be forwarded to ASR WHILE TTS plays. Below it = echo residual /
        // headset bleed -> dropped, so ASR can't transcribe our own TTS (no feedback loop).
        // Linear rms: quiet room noise ~0.001-0.003, post-AEC TTS residual ~0.005-0.02, real
        // speech at the mic ~0.05+. 0.03 sits above residual, below speech. Raise if a loop
        // still leaks; lower if the user can't be heard over TTS.
        private const val AEC_DOUBLE_TALK_RMS = 0.03f
        // How long the echo gate stays armed after the player reports not-playing. Covers the
        // last buffered TTS audio leaving the speaker (AudioTrack flips state early) + room
        // reverb tail. Must exceed StreamingAudioPlayer output latency + reverb (~300-500ms).
        private const val AEC_TAIL_HANGOVER_MS = 600L
        private const val AEC_GATE_LOG_INTERVAL_MS = 300L
        // Energy-based barge-in (stop TTS when the mic gets loud) is disabled: ambient
        // noise triggered it too easily. TTS now plays to completion; the user is still
        // captured during playback via AEC and their turn is queued to play afterward.
        // Flip back to true to re-enable the (unchanged) barge-in logic below.
        private const val BARGE_IN_ENABLED = false
        private const val BARGE_IN_LEVEL = 0.16f
        private const val BARGE_IN_CONSECUTIVE_CHUNKS = 3
        private const val BARGE_IN_REARM_MS = 150L
        private const val AUDIO_PERMISSION_PREFS = "audio_permissions"
        private const val BLUETOOTH_PERMISSION_ASKED = "bluetooth_connect_asked"
        private const val SITE_PREFS = "site"
        private const val SITE_SESSION_ACTIVE = "session_active"
        private val MODEL_CLEANUP_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var PREVIOUS_MAIN_MODEL_CLEANUP: Job? = null
    }
}
