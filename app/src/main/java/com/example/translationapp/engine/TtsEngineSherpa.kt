package com.example.translationapp.engine

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig

// StreamMetrics nằm trong engine/Engines.kt (contract chung) — cùng package nên không cần import.

internal data class TtsVoiceConfig(
    val subDir: String,
    val modelFile: String,
    val lexiconFile: String? = null,
    val dataDir: String? = "espeak-ng-data",
    val ruleFstFiles: List<String> = emptyList(),
    val warmUpText: String,
)

internal fun ttsVoiceConfig(lang: Lang): TtsVoiceConfig = when (lang) {
    Lang.EN -> TtsVoiceConfig(
        subDir = "models/tts/en",
        modelFile = "en_US-amy-medium.onnx",
        warmUpText = "hello",
    )
    Lang.VI -> TtsVoiceConfig(
        subDir = "models/tts/vi",
        modelFile = "vi_VN-vais1000-medium.onnx",
        warmUpText = "xin chào",
    )
    Lang.ZH -> TtsVoiceConfig(
        subDir = "models/tts/zh",
        modelFile = "zh_CN-huayan-x_low.onnx",
        lexiconFile = "lexicon.txt",
        dataDir = null,
        warmUpText = "你好",
    )
}

/**
 * TTS THẬT bằng sherpa-onnx OfflineTts. Owner: Khang-Water.
 *
 * Chạy voice VITS/Piper .onnx qua sherpa-onnx OfflineTts — không cần build NDK.
 * Voice tải sẵn vào assets/models/tts/{en,vi,zh}/ bằng scripts/setup-libs.sh.
 *
 * LƯU Ý quan trọng: espeak-ng (Piper dùng để phoneme hoá) mở file bằng đường dẫn
 * THẬT trên disk, KHÔNG đọc được trực tiếp từ assets. Vì vậy lần đầu phải copy
 * thư mục model từ assets ra filesDir rồi truyền absolute path (assetManager = null).
 * Đây chính là copyDataDir() trong app mẫu sherpa-onnx Android.
 *
 * Mỗi Lang nạp 1 OfflineTts riêng, lazy + cache. Lần init đầu (copy ~60MB) chạy
 * ở thread nền nên gọi synthesize()/warmUp() ngoài main thread.
 */
class TtsEngineSherpa(
    private val context: Context,
    // Override cho bench A/B (TtsDeviceBench): null = mặc định production.
    private val numThreadsOverride: Int? = null,
    private val providerOverride: String? = null,
) : TtsEngine {

    private val engines = ConcurrentHashMap<Lang, OfflineTts>()
    private val warmedVoices = ConcurrentHashMap.newKeySet<Lang>()
    private val loadMs = ConcurrentHashMap<Lang, Long>()
    private val locks = ConcurrentHashMap<Lang, Any>()

    /** Đủ asset trong bundle để warm-up voice [lang] không (gate UI trước khi gọi warmUp). */
    fun canWarmUp(lang: Lang): Boolean = hasRequiredAssets(ttsVoiceConfig(lang))

    /** Voice [lang] đã nạp engine chưa (đã warm-up). */
    fun isWarmedUp(lang: Lang): Boolean = lang in warmedVoices

    private fun hasRequiredAssets(voice: TtsVoiceConfig): Boolean {
        val required = buildList {
            add(voice.modelFile)
            add("tokens.txt")
            voice.lexiconFile?.let { add(it) }
            addAll(voice.ruleFstFiles)
        }
        val assetFiles = context.assets.list(voice.subDir)?.toSet() ?: return false
        if (!required.all { it in assetFiles }) return false
        return voice.dataDir == null || context.assets.list("${voice.subDir}/${voice.dataDir}") != null
    }

    /** Copy thư mục model từ assets ra filesDir lần đầu; trả về thư mục trên disk. */
    private fun ensureOnDisk(lang: Lang): File {
        val voice = ttsVoiceConfig(lang)
        val sub = voice.subDir
        val dest = File(context.filesDir, sub)
        val marker = File(dest, ".ready")
        val ready = "tts:${voice.modelFile}:4"
        // Copy lại khi marker thiếu HOẶC file voice đích chưa có trên disk: xử lý cả
        // install cũ đã đổi voice (marker còn từ voice trước) + tự lành nếu copy dở.
        if (!marker.exists() || marker.readText() != ready || !File(dest, voice.modelFile).exists()) {
            if ((context.assets.list(sub)?.size ?: 0) == 0) {
                throw IllegalStateException(
                    "Thiếu model TTS trong assets: $sub. Chạy 'bash scripts/setup-libs.sh'."
                )
            }
            copyAssetDir(sub, dest)
            marker.writeText(ready)
        }
        return dest
    }

    /** Copy đệ quy 1 thư mục assets ra disk. */
    private fun copyAssetDir(assetPath: String, dest: File) {
        val children = context.assets.list(assetPath) ?: emptyArray()
        dest.mkdirs()
        for (name in children) {
            val childAsset = "$assetPath/$name"
            val grand = context.assets.list(childAsset) ?: emptyArray()
            if (grand.isEmpty()) {
                // file
                context.assets.open(childAsset).use { input ->
                    File(dest, name).outputStream().use { input.copyTo(it) }
                }
            } else {
                copyAssetDir(childAsset, File(dest, name))
            }
        }
    }

    private fun configFor(lang: Lang, provider: String): OfflineTtsConfig {
        val voice = ttsVoiceConfig(lang)
        val dir = ensureOnDisk(lang).absolutePath
        return OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = "$dir/${voice.modelFile}",
                    tokens = "$dir/tokens.txt",
                    lexicon = voice.lexiconFile?.let { "$dir/$it" }.orEmpty(),
                    dataDir = voice.dataDir?.let { "$dir/$it" }.orEmpty(),
                ),
                numThreads = numThreadsOverride ?: InferenceThreadPolicy.tts,
                provider = provider,
            ),
            ruleFsts = voice.ruleFstFiles.joinToString(",") { "$dir/$it" },
            // 1 câu/callback -> text MT nhiều câu tự stream theo câu (callback dày,
            // chunk đầu tới sớm). Bổ trợ cho TextSegmenter (lo chunk đầu ngắn).
            maxNumSentences = 1,
        )
    }

    /**
     * Lock riêng từng Lang -> nạp/warm-up lang này không chặn lượt synth đầu của lang
     * kia. Cũng serialize MỌI generate() trên cùng engine: sherpa OfflineTts không cam
     * kết thread-safe — warmUp nền chạy đè lượt synth của user (mở app rồi nói ngay)
     * có thể crash/garble. Giữ lock suốt lượt synth: warmup chờ, không sao (nó ở nền).
     */
    private fun lockFor(lang: Lang): Any = locks.computeIfAbsent(lang) { Any() }

    /** Lazy-init + cache OfflineTts cho từng Lang (paths là disk thật, không assetManager). */
    private fun ttsFor(lang: Lang): OfflineTts {
        engines[lang]?.let { return it }
        return synchronized(lockFor(lang)) {
            engines[lang] ?: run {
                val t0 = System.nanoTime()
                val engine = buildEngine(lang) // gồm copy assets->disk lần đầu
                loadMs[lang] = (System.nanoTime() - t0) / 1_000_000
                engines[lang] = engine
                engine
            }
        }
    }

    /** EN thử xnnpack; VI/ZH dùng CPU vì các voice này từng native-abort trong provider init. */
    private fun buildEngine(lang: Lang): OfflineTts {
        val preferred = providerOverride ?: if (lang == Lang.EN) "xnnpack" else "cpu"
        if (preferred != "cpu") {
            runCatching { OfflineTts(config = configFor(lang, preferred)) }
                .onSuccess { Log.i("TtsMetrics", "engine $lang provider=$preferred"); return it }
                .onFailure { Log.w("TtsMetrics", "$preferred fail $lang -> cpu: ${it.message}") }
        }
        Log.i("TtsMetrics", "engine $lang provider=cpu")
        return OfflineTts(config = configFor(lang, "cpu"))
    }

    /** Cold-start: thời gian nạp model lần đầu (gồm copy ra disk). 0 nếu chưa nạp. */
    fun modelLoadMs(lang: Lang): Long = loadMs[lang] ?: 0L

    fun releaseExcept(keep: Set<Lang>) {
        val victims = engines.keys.filter { it !in keep }
        for (lang in victims) {
            val lock = lockFor(lang)
            synchronized(lock) {
                engines.remove(lang)?.let { engine ->
                    runCatching { engine.release() }
                        .onFailure { Log.w("TtsMetrics", "release $lang failed: ${it.message}") }
                }
                warmedVoices.remove(lang)
                loadMs.remove(lang)
            }
            locks.remove(lang)
        }
    }

    fun releaseAll() {
        releaseExcept(emptySet())
    }

    /** Sample rate voice của lang (nạp engine nếu chưa) — để pre-create AudioTrack. */
    fun sampleRate(lang: Lang): Int = ttsFor(lang).sampleRate()

    /** Kích thước file .onnx voice (byte). 0 nếu chưa copy ra disk. */
    fun modelSizeBytes(lang: Lang): Long =
        ttsVoiceConfig(lang).let { File(File(context.filesDir, it.subDir), it.modelFile).length() }

    override fun synthesize(text: String, lang: Lang): TtsResult {
        val tts = ttsFor(lang)          // nạp model ngoài phép đo (đồng bộ synthesizeStreaming)
        val start = System.nanoTime()
        val audio = synchronized(lockFor(lang)) {
            tts.generate(text = text, sid = 0, speed = 1.0f)
        }
        val latencyMs = (System.nanoTime() - start) / 1_000_000
        return TtsResult(audio.samples, audio.sampleRate, latencyMs)
    }

    /**
     * TTS streaming: truyền toàn bộ text vào generateWithCallback, sherpa-onnx/VITS
     * sẽ emit chunk theo câu tự nhiên. onChunk(samples, sampleRate) được gọi ngay khi
     * sinh được mỗi chunk — playback segment trước chồng synth segment sau.
     * firstAudioMs = TTFA user-perceived: từ lúc CÓ TEXT tới chunk đầu.
     */
    override fun synthesizeStreaming(
        text: String,
        lang: Lang,
        onChunk: (FloatArray, Int) -> Unit,
    ): StreamMetrics {
        val tts = ttsFor(lang)
        val sampleRate = tts.sampleRate()
        val start = System.nanoTime()
        var firstAudioNs = 0L
        var prevChunkNs = 0L
        var gapSumNs = 0L
        var gapMaxNs = 0L
        var chunks = 0
        var totalSamples = 0L
        synchronized(lockFor(lang)) {
            tts.generateWithCallback(text = text, sid = 0, speed = 1.0f) { samples ->
                val now = System.nanoTime()
                if (firstAudioNs == 0L) firstAudioNs = now
                if (prevChunkNs != 0L) {
                    val gap = now - prevChunkNs
                    gapSumNs += gap
                    if (gap > gapMaxNs) gapMaxNs = gap
                }
                prevChunkNs = now
                chunks++
                totalSamples += samples.size
                runCatching { onChunk(samples, sampleRate) }
                    .onFailure { Log.w("TtsMetrics", "onChunk ném exception (đã nuốt): ${it.message}") }
                1
            }
        }
        val endNs = System.nanoTime()
        val firstAudioMs = if (firstAudioNs != 0L) (firstAudioNs - start) / 1_000_000 else 0L
        val totalMs = (endNs - start) / 1_000_000
        val audioMs = if (sampleRate > 0) totalSamples * 1000 / sampleRate else 0L
        val gapCount = chunks - 1
        val meanChunkGapMs = if (gapCount > 0) gapSumNs / gapCount / 1_000_000 else 0L
        val maxChunkGapMs = gapMaxNs / 1_000_000
        val rtf = if (audioMs > 0) totalMs.toFloat() / audioMs else 0f
        Log.i(
            "TtsMetrics",
            "lang=$lang ttfa=${firstAudioMs}ms total=${totalMs}ms audio=${audioMs}ms " +
                "rtf=${"%.2f".format(rtf)} chunks=$chunks gapMean=${meanChunkGapMs}ms " +
                "gapMax=${maxChunkGapMs}ms sr=$sampleRate chars=${text.length}",
        )
        return StreamMetrics(
            firstAudioMs, totalMs, audioMs, sampleRate, chunks,
            normMs = 0, meanChunkGapMs, maxChunkGapMs,
        )
    }

    /**
     * Nạp trước voice (copy + init) + synth "mồi" 1 chuỗi ngắn rồi vứt samples, để prime
     * espeak-ng dict + ONNX Runtime memory arena ngay lúc mở app -> TTFA lượt Đọc đầu
     * tiên xấp xỉ các lượt sau (không còn gánh lần-đầu). Vứt samples (không phát ra
     * AudioTrack). Chạy ở thread nền.
     */
    fun warmUp(lang: Lang) {
        val tts = ttsFor(lang)
        synchronized(lockFor(lang)) {
            tts.generate(text = ttsVoiceConfig(lang).warmUpText, sid = 0, speed = 1.0f)
        }
        warmedVoices += lang
    }
}
