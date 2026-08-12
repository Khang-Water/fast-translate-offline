package com.example.translationapp.ui

import android.os.Bundle
import android.os.Debug
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.translationapp.R
import com.example.translationapp.audio.StreamingAudioPlayer
import com.example.translationapp.databinding.ActivityTtsDemoBinding
import com.example.translationapp.engine.Lang
import com.example.translationapp.engine.StreamMetrics
import com.example.translationapp.engine.TtsEngineSherpa
import com.example.translationapp.engine.VietnameseTtsNormalizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Màn hình demo CHỈ TTS (Piper qua sherpa-onnx).
 * Nhập text -> chọn EN/VI -> Đọc -> phát audio + hiện metrics.
 *
 * Phần ASR/MT/push-to-talk (MainActivity) giữ nguyên để phát triển tiếp sau demo.
 */
class TtsDemoActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTtsDemoBinding
    private val tts by lazy { TtsEngineSherpa(applicationContext) }

    private fun currentLang(): Lang = when (binding.langGroup.checkedButtonId) {
        R.id.btnLangEn -> Lang.EN
        R.id.btnLangZh -> Lang.ZH
        else -> Lang.VI
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTtsDemoBinding.inflate(layoutInflater)
        setContentView(binding.root)

 binding.langGroup.check(R.id.btnLangVi)
 applyDebugIntent()

 // Avoid TTS synthesis during onCreate; native TTS crashes cannot be caught by runCatching.
 binding.btnSpeak.setOnClickListener { speak() }
 }

 private fun applyDebugIntent() {
 when (intent.getStringExtra("lang")?.uppercase(Locale.US)) {
 "EN" -> binding.langGroup.check(R.id.btnLangEn)
 "ZH" -> binding.langGroup.check(R.id.btnLangZh)
 else -> binding.langGroup.check(R.id.btnLangVi)
 }
 intent.getStringExtra("text")?.let(binding.inputText::setText)
 if (intent.getBooleanExtra("autoSpeak", false)) {
 binding.root.post { speak() }
 }
 }

 private fun speak() {
        val rawText = binding.inputText.text?.toString()?.trim().orEmpty()
        if (rawText.isEmpty()) {
            toast(getString(R.string.tts_empty_input))
            return
        }
        val lang = currentLang()
        val text = if (lang == Lang.VI) VietnameseTtsNormalizer.normalize(rawText) else rawText
        binding.btnSpeak.isEnabled = false
        binding.metricsText.text = getString(R.string.tts_loading)

        lifecycleScope.launch {
            try {
                // Streaming: phát chunk ngay khi sinh -> đo TTFA (time-to-first-audio).
                val metrics = withContext(Dispatchers.Default) {
                    val sp = StreamingAudioPlayer()
                    try {
                        tts.synthesizeStreaming(text, lang) { samples, sr ->
                            if (!sp.started) sp.start(sr)
                            sp.write(samples)
                        }
                    } finally {
                        sp.stop()
                    }
                }

                val ram = readRam()
                val loadMs = tts.modelLoadMs(lang)
                val modelBytes = tts.modelSizeBytes(lang)

                Log.d(
                    "Metrics",
                    "TTS-stream lang=$lang ttfa=${metrics.firstAudioMs}ms total=${metrics.totalMs}ms " +
                        "audio=${metrics.audioMs}ms rtf=${"%.2f".format(rtf(metrics))} chunks=${metrics.chunks} " +
                        "sr=${metrics.sampleRate} chars=${text.length} load=${loadMs}ms " +
                        "model=${modelBytes / 1_000_000}MB pss=${ram.first}MB native=${ram.second}MB",
                )
                binding.metricsText.text =
                    buildMetricsText(metrics, text.length, loadMs, modelBytes, ram)
            } catch (e: Throwable) {
                Log.e("Metrics", "TTS error", e)
                binding.metricsText.text = getString(R.string.tts_error, e.message ?: e.javaClass.simpleName)
            } finally {
                binding.btnSpeak.isEnabled = true
            }
        }
    }

    private fun rtf(m: StreamMetrics): Double =
        if (m.audioMs > 0) m.totalMs.toDouble() / m.audioMs else 0.0

    /** Trả (PSS MB, native heap MB) của process hiện tại. */
    private fun readRam(): Pair<Int, Int> {
        val mi = Debug.MemoryInfo()
        Debug.getMemoryInfo(mi)
        val pssMb = mi.totalPss / 1024                       // totalPss tính bằng KB
        val nativeMb = (Debug.getNativeHeapAllocatedSize() / (1024 * 1024)).toInt()
        return pssMb to nativeMb
    }

    private fun buildMetricsText(
        m: StreamMetrics,
        chars: Int,
        loadMs: Long,
        modelBytes: Long,
        ram: Pair<Int, Int>,
    ): String {
        val synthSec = m.totalMs / 1000.0
        val totalSamples = m.audioMs * m.sampleRate / 1000.0
        val samplesPerSec = if (synthSec > 0) totalSamples / synthSec else 0.0
        val charsPerSec = if (synthSec > 0) chars / synthSec else 0.0
        val rtfVal = rtf(m)
        val xRealtime = if (rtfVal > 0) 1.0 / rtfVal else 0.0
        val modelMb = modelBytes / 1_000_000.0
        val l = Locale.US
        return buildString {
            appendLine("TTFA: ${m.firstAudioMs} ms")
            appendLine("Synth: ${m.totalMs} ms · Audio: ${m.audioMs} ms")
            appendLine(String.format(l, "RTF: %.2f · %.2f× realtime", rtfVal, xRealtime))
            appendLine(String.format(l, "Throughput: %.0f mẫu/s · %.1f ký tự/s", samplesPerSec, charsPerSec))
            appendLine("Chunks: ${m.chunks} · ${m.sampleRate} Hz · $chars ký tự")
            appendLine(String.format(l, "Model: %.1f MB · cold-start %d ms", modelMb, loadMs))
            append("RAM: PSS ${ram.first} MB · native ${ram.second} MB")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
