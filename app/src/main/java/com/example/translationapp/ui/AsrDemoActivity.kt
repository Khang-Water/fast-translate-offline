package com.example.translationapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.translationapp.R
import com.example.translationapp.audio.AudioPlayer
import com.example.translationapp.audio.AudioRecorder
import com.example.translationapp.audio.WavPcm
import com.example.translationapp.audio.WavReader
import com.example.translationapp.databinding.ActivityMainBinding
import com.example.translationapp.engine.AsrResult
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.AsrRegistry
import com.example.translationapp.feature_asr.cache.AsrSessionCache
import com.example.translationapp.feature_asr.cache.CachedAudioFile
import com.example.translationapp.feature_asr.streaming.StreamingAsrEvent
import com.example.translationapp.feature_asr.streaming.StreamingAsrSession
import com.example.translationapp.feature_asr.streaming.StreamingTranscriptCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AsrDemoActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    private val transcriptAdapter = AsrTranscriptAdapter()
    private val registry by lazy { AsrRegistry(applicationContext) }
    private val sessionCache by lazy { AsrSessionCache(File(cacheDir, "asr")) }
    private val wavReader = WavReader()
    private val audioPlayer = AudioPlayer()

    private var recorder: AudioRecorder? = null
    private var currentStreamingSession: StreamingAsrSession? = null
    private var recordingJob: Job? = null
    private var streamingWarmupJob: Job? = null
    private var lastAudioUri: Uri? = null
    private var lastAudioLabel: String? = null
    private var activeRunId = 0L
    @Volatile private var lastStreamingModeNote: String? = null

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) toast(getString(R.string.mic_permission_required))
        }

    private val pickAudio =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                lastAudioUri = uri
                lastAudioLabel = displayName(uri)
                updateSelectedAudioText()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupNavigation()
        setupVoiceTab()
        setupAsrTools()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        warmUpStreamingRecognizer()
    }

    override fun onDestroy() {
        recorder?.requestStop()
        recordingJob?.cancel()
        streamingWarmupJob?.cancel()
        currentStreamingSession?.release()
        registry.release()
        super.onDestroy()
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_voice -> {
                    binding.containerVoice.visibility = View.VISIBLE
                    binding.containerText.visibility = View.GONE
                    true
                }
                R.id.nav_text -> {
                    binding.containerVoice.visibility = View.GONE
                    binding.containerText.visibility = View.VISIBLE
                    true
                }
                else -> false
            }
        }
    }

    private fun setupVoiceTab() {
        binding.transcriptList.layoutManager = LinearLayoutManager(this)
        binding.transcriptList.adapter = transcriptAdapter
        binding.directionGroup.check(R.id.btnVi)
        binding.textDirectionGroup.check(R.id.btnTextVi)
        setupDirectionSync()

        binding.btnTalk.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startRecording()
                    view.performClick()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopRecording()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupAsrTools() {
        binding.metricsText.text = getString(R.string.asr_metrics_empty)

        binding.btnPickAudio.setOnClickListener {
            pickAudio.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*"))
        }
        binding.btnRunAudio.setOnClickListener {
            runSelectedAudio()
        }
        updateSelectedAudioText()
    }

    private fun currentLang(): Lang =
        if (binding.containerText.visibility == View.VISIBLE) {
            when (binding.textDirectionGroup.checkedButtonId) {
                R.id.btnTextVi -> Lang.VI
                R.id.btnTextZh -> Lang.ZH
                else -> Lang.EN
            }
        } else {
            when (binding.directionGroup.checkedButtonId) {
                R.id.btnVi -> Lang.VI
                R.id.btnZh -> Lang.ZH
                else -> Lang.EN
            }
        }

    private fun setupDirectionSync() {
        binding.directionGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val targetId = when (checkedId) {
                R.id.btnVi -> R.id.btnTextVi
                R.id.btnZh -> R.id.btnTextZh
                else -> R.id.btnTextEn
            }
            if (binding.textDirectionGroup.checkedButtonId != targetId) {
                binding.textDirectionGroup.check(targetId)
            }
        }
        binding.textDirectionGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val targetId = when (checkedId) {
                R.id.btnTextVi -> R.id.btnVi
                R.id.btnTextZh -> R.id.btnZh
                else -> R.id.btnEn
            }
            if (binding.directionGroup.checkedButtonId != targetId) {
                binding.directionGroup.check(targetId)
            }
            updateSelectedAudioText()
        }
    }

    private fun startRecording() {
        if (recordingJob?.isActive == true) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        transcriptAdapter.clear()
        binding.transcriptText.text = ""
        binding.metricsText.text = getString(R.string.asr_processing)
        binding.btnTalk.text = getString(R.string.listening)
        lastStreamingModeNote = null
        sessionCache.clearOldSessions()

        val lang = currentLang()
        val runId = nextRunId()
        val rec = AudioRecorder(applicationContext)
        val sessionDir = sessionCache.newSession()
        val audioCache = CachedAudioFile(File(sessionDir, "audio.pcm"), rec.sampleRate)
        val transcriptCache = StreamingTranscriptCache(File(sessionDir, "streaming"))
        val session = StreamingAsrSession(
            lang = lang,
            registry = registry,
            transcriptCache = transcriptCache,
            onEvent = { event ->
                lifecycleScope.launch(Dispatchers.Main) {
                    if (isActiveRun(runId)) {
                        handleStreamingEvent(event, transcriptCache.file)
                    }
                }
            },
        )

        currentStreamingSession = session
        recorder = rec
        rec.start()

        recordingJob = lifecycleScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    var readStarted = false
                    try {
                        session.prepare()
                        readStarted = true
                        rec.readUntilStopped(
                            onChunk = { chunk ->
                                audioCache.append(chunk)
                                session.acceptPcm(chunk, rec.sampleRate)
                            },
                            collectFinalAudio = false,
                        )
                        recorder = null
                        if (audioCache.sampleCount == 0) {
                            null
                        } else {
                            session.finish().also {
                                lastStreamingModeNote = streamingModeNote()
                            }
                        }
                    } finally {
                        if (!readStarted) {
                            rec.requestStop()
                            rec.readUntilStopped(onChunk = null, collectFinalAudio = false)
                            recorder = null
                        }
                    }
                }
            }

            currentStreamingSession = null
            binding.btnTalk.text = getString(R.string.hold_to_talk)
            outcome.onSuccess { result ->
                showStreamingComplete(result, transcriptCache.file)
            }.onFailure { error ->
                showError(error.message ?: getString(R.string.asr_error))
            }
        }
    }

    private fun stopRecording() {
        binding.btnTalk.text = getString(R.string.processing)
        recorder?.requestStop()
    }

    private fun handleStreamingEvent(event: StreamingAsrEvent, cacheFile: File) {
        if (event.isFinal) {
            val signalText = event.mtSignal?.let { "MT signal segment=${it.segmentIndex} sent" }
                ?: "MT signal pending"
            transcriptAdapter.addFinal(
                text = event.text,
                mtSignal = signalText,
                meta = "ASR final segment=${event.segmentIndex} reason=${event.reason}",
            )
        } else {
            transcriptAdapter.showPartial(
                text = event.text,
                meta = "ASR partial segment=${event.segmentIndex}",
            )
        }
        binding.transcriptText.text = event.text
        binding.metricsText.text = buildString {
            appendLine("Streaming cache: ${cacheFile.absolutePath}")
            if (event.isFinal) {
                appendLine("ASR final segment=${event.segmentIndex} reason=${event.reason}")
                event.mtSignal?.let { append("MT signal segment=${it.segmentIndex} sent") }
            } else {
                append("ASR partial segment=${event.segmentIndex}")
            }
        }
        binding.transcriptList.scrollToPosition(transcriptAdapter.itemCount - 1)
    }

    private fun showStreamingComplete(result: AsrResult?, cacheFile: File) {
        if (result == null) {
            binding.metricsText.text = getString(R.string.asr_empty_audio)
            transcriptAdapter.addStatus(getString(R.string.asr_empty_audio), "")
            return
        }
        if (result.text.isNotBlank()) {
            binding.transcriptText.text = result.text
        }
        binding.metricsText.text = buildString {
            appendLine("Streaming ASR complete.")
            appendLine("Latency: ${result.latencyMs} ms")
            lastStreamingModeNote?.let { appendLine(it) }
            append("Cache: ${cacheFile.absolutePath}")
        }
    }

    private fun runSelectedAudio() {
        val runId = nextRunId()
        transcriptAdapter.clear()
        binding.transcriptText.text = ""
        binding.metricsText.text = getString(R.string.asr_processing)
        lifecycleScope.launch {
            val lang = currentLang()
            val selectedUri = lastAudioUri
            val result = runCatching {
                val selectedAudio = withContext(Dispatchers.IO) {
                    if (selectedUri == null) {
                        val assetPath = defaultSmokeAssetPath(lang)
                        SelectedAudio(
                            wav = readWavFromAsset(assetPath),
                            label = assetPath,
                        )
                    } else {
                        SelectedAudio(
                            wav = readWavFromUri(selectedUri),
                            label = lastAudioLabel ?: displayName(selectedUri),
                        )
                    }
                }
                audioPlayer.play(selectedAudio.wav.pcm, selectedAudio.wav.sampleRate)
                toast(getString(R.string.asr_playing_audio))
                withContext(Dispatchers.IO) {
                    decodeStreamingWav(
                        wav = selectedAudio.wav,
                        displayName = selectedAudio.label,
                        lang = lang,
                        realtimePlayback = true,
                        runId = runId,
                    )
                }
            }
            result.onSuccess { uiResult ->
                if (!isActiveRun(runId)) return@onSuccess
                binding.transcriptText.text = uiResult.asrResult.text
                binding.metricsText.text = uiResult.metricsText
                transcriptAdapter.addStatus(uiResult.asrResult.text, uiResult.metricsText)
                binding.transcriptList.scrollToPosition(transcriptAdapter.itemCount - 1)
            }.onFailure { error ->
                if (!isActiveRun(runId)) return@onFailure
                showError(error.message ?: getString(R.string.asr_error))
            }
        }
    }

    private fun warmUpStreamingRecognizer() {
        streamingWarmupJob?.cancel()
        streamingWarmupJob = lifecycleScope.launch(Dispatchers.IO) {
            runCatching { registry.getStreamingRecognizer(Lang.VI) }
            runCatching { registry.getStreamingRecognizer(Lang.EN) }
            runCatching { registry.getStreamingRecognizer(Lang.ZH) }
        }
    }

    private fun showError(message: String) {
        binding.metricsText.text = message
        transcriptAdapter.addStatus(getString(R.string.asr_error), message)
        toast(message)
    }

    private fun displayName(uri: Uri): String = uri.lastPathSegment ?: uri.toString()

    private fun defaultSmokeAssetPath(lang: Lang): String = when (lang) {
        Lang.VI -> "models/asr_streaming/vi/test_wavs/0.wav"
        Lang.EN -> "models/asr_streaming/en/test_wavs/0.wav"
        Lang.ZH -> "models/asr_streaming/zh/test_wavs/DEV_T0000000000.wav"
    }

    private fun updateSelectedAudioText() {
        binding.selectedAudioText.text = lastAudioLabel ?: defaultSmokeAssetPath(currentLang())
    }

    private fun readWavFromUri(uri: Uri): WavPcm =
        contentResolver.openInputStream(uri).use { input ->
            wavReader.read(requireNotNull(input))
        }

    private fun readWavFromAsset(assetPath: String): WavPcm =
        assets.open(assetPath).use { input -> wavReader.read(input) }

    private suspend fun decodeStreamingWav(
        wav: WavPcm,
        displayName: String,
        lang: Lang,
        realtimePlayback: Boolean,
        runId: Long,
    ): AsrUiResult {
        sessionCache.clearOldSessions()
        val sessionDir = sessionCache.newSession()
        val transcriptCache = StreamingTranscriptCache(File(sessionDir, "streaming"))
        val session = StreamingAsrSession(
            lang = lang,
            registry = registry,
            transcriptCache = transcriptCache,
            onEvent = { event ->
                lifecycleScope.launch(Dispatchers.Main) {
                    if (isActiveRun(runId)) {
                        handleStreamingEvent(event, transcriptCache.file)
                    }
                }
            },
        )

        withContext(Dispatchers.Main) {
            if (isActiveRun(runId)) {
                currentStreamingSession = session
            }
        }

        val startedAt = System.nanoTime()
        val streamingResult = try {
            session.prepare()
            feedWavInChunks(session, wav, realtimePlayback)
            session.finish()
        } finally {
            withContext(Dispatchers.Main) {
                if (isActiveRun(runId) && currentStreamingSession === session) {
                    currentStreamingSession = null
                }
            }
        }
        val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000).coerceAtLeast(1L)
        val audioMs = wav.pcm.size * 1000L / wav.sampleRate
        val rtf = elapsedMs.toDouble() / audioMs.coerceAtLeast(1L).toDouble()
        val modeNote = streamingModeNote()
        val metrics = buildString {
            appendLine("Streaming ASR complete.")
            appendLine("Latency: $elapsedMs ms")
            appendLine("RTF: ${"%.3f".format(rtf)}")
            appendLine(modeNote)
            appendLine("Cache: ${transcriptCache.file.absolutePath}")
            append("Audio: $displayName")
        }
        return AsrUiResult(
            asrResult = streamingResult.copy(latencyMs = elapsedMs),
            metricsText = metrics,
        )
    }

    private suspend fun feedWavInChunks(
        session: StreamingAsrSession,
        wav: WavPcm,
        realtimePlayback: Boolean,
    ) {
        val chunkSamples = (wav.sampleRate / 10).coerceAtLeast(1)
        var offset = 0
        while (offset < wav.pcm.size) {
            val end = minOf(offset + chunkSamples, wav.pcm.size)
            session.acceptPcm(wav.pcm.copyOfRange(offset, end), wav.sampleRate)
            if (realtimePlayback) {
                val chunkMs = (end - offset) * 1000L / wav.sampleRate
                delay(chunkMs.coerceAtLeast(1L))
            }
            offset = end
        }
    }

    private fun streamingModeNote(): String =
        "Production path: streaming ASR only"

    private fun nextRunId(): Long {
        activeRunId += 1
        return activeRunId
    }

    private fun isActiveRun(runId: Long): Boolean = activeRunId == runId

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private data class SelectedAudio(
        val wav: WavPcm,
        val label: String,
    )

    private data class AsrUiResult(
        val asrResult: AsrResult,
        val metricsText: String,
    )
}
