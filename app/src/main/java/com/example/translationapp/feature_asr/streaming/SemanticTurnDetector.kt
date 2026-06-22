package com.example.translationapp.feature_asr.streaming

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.translationapp.engine.BertWordPieceTokenizer
import com.example.translationapp.engine.OrtSessionOptionsFactory
import com.example.translationapp.engine.VibertCapuRestorer
import java.io.File
import java.nio.LongBuffer

/**
 * Text-based semantic turn detector. Returns P(end-of-turn) for an ASR hypothesis so the
 * segment controller can finalize a turn on linguistic completeness, not just silence.
 */
interface SemanticTurnDetector {
    /** Probability in [0,1] that [text] is a complete turn; a negative value means "no opinion". */
    fun pEnd(text: String): Float

    companion object {
        const val NO_OPINION = -1f
    }
}

/**
 * Lightweight guard for Mandarin streaming ASR.
 *
 * There is no bundled Chinese turn classifier yet, so this detector is deliberately conservative:
 * it only delays finalization for obvious unfinished endings such as conjunctions or prepositions.
 * Ambiguous text returns NO_OPINION and falls back to the regular silence/stability rules.
 */
class ChineseHeuristicTurnDetector : SemanticTurnDetector {
    override fun pEnd(text: String): Float {
        val compact = text
            .trim()
            .replace(Regex("\\s+"), "")

        if (compact.isEmpty()) return SemanticTurnDetector.NO_OPINION
        if (completeEndings.any { compact.endsWith(it) }) return 0.95f
        if (incompleteEndings.any { compact.endsWith(it) }) return 0.05f
        return SemanticTurnDetector.NO_OPINION
    }

    private companion object {
        val completeEndings = listOf(
            "\u3002",
            "\uff01",
            "\uff1f",
            "!",
            "?",
            "\u5417",
            "\u5427",
            "\u5462",
            "\u4e86",
            "\u554a",
            "\u5440",
        )

        val incompleteEndings = listOf(
            "\u56e0\u4e3a",
            "\u5982\u679c",
            "\u867d\u7136",
            "\u4f46\u662f",
            "\u7136\u540e",
            "\u6240\u4ee5",
            "\u800c\u4e14",
            "\u6216\u8005",
            "\u8fd8\u6709",
            "\u6211\u60f3",
            "\u6211\u89c9\u5f97",
            "\u6211\u4eec",
            "\u8fd9\u4e2a",
            "\u90a3\u4e2a",
            "\u5728",
            "\u628a",
            "\u88ab",
            "\u7ed9",
            "\u5bf9",
            "\u548c",
            "\u8ddf",
            "\u4ece",
            "\u5230",
            "\u6bd4",
            "\u8ba9",
            "\u8981",
            "\u4f1a",
            "\u53ef\u4ee5",
            "\u6ca1\u6709",
        )
    }
}

/**
 * Namo-Turn-Detector-v1-Vietnamese (DistilBERT multilingual-cased, int8 ONNX).
 *
 * Failure-safe: any missing asset / load / inference error makes [pEnd] return [NO_OPINION]
 * so the controller silently falls back to the existing silence rules (same convention as
 * the TTS passthrough path).
 *
 * Reuses the on-device ONNX pattern from OnnxTranslator: shared OrtEnvironment + copy asset
 * to filesDir + SessionOptions(2 threads, ALL_OPT).
 */
class EnglishHeuristicTurnDetector : SemanticTurnDetector {
    override fun pEnd(text: String): Float {
        val normalized = text.trim().lowercase()
        if (normalized.isEmpty()) return SemanticTurnDetector.NO_OPINION
        if (terminalPunctuation.any { normalized.endsWith(it) }) return 0.95f
        if (incompleteTails.any { normalized.endsWith(it) }) return 0.05f
        if (completeTails.any { normalized.endsWith(it) }) return 0.9f
        return SemanticTurnDetector.NO_OPINION
    }

    private companion object {
        val terminalPunctuation = listOf(".", "?", "!")
        val incompleteTails = listOf(
            " and",
            " or",
            " but",
            " because",
            " if",
            " when",
            " while",
            " to",
            " of",
            " for",
            " with",
            " is",
            " are",
            " was",
            " were",
            " will",
            " can",
            " should",
            " would",
            " i want to",
            " i need to",
        )
        val completeTails = listOf(
            " finished",
            " done",
            " tomorrow",
            " today",
            " now",
            " please",
            " thank you",
            " thanks",
            " goodbye",
        )
    }
}

class NamoTurnDetector(
    private val context: Context,
    private val config: Config,
) : SemanticTurnDetector {

    /**
     * Per-language wiring. Only the fine-tuned weights and optional text preprocessing differ
     * across VI/EN/ZH; the tokenizer + inference path are shared.
     *
     * @param assetDir   asset dir holding `model_int8.onnx` + `vocab.txt` for this language
     * @param warmUpText text that exercises the [preprocess] + classify chain on the cold path
     * @param preprocess ASR text -> model input. VI restores ALL-CAPS->cased+punct (the model is
     *                   cased); EN (NeMo lowercase) and ZH (no case) have no restorer -> identity.
     */
    data class Config(
        val assetDir: String,
        val warmUpText: String,
        val maxLen: Int = BertWordPieceTokenizer.DEFAULT_MAX_LEN,
        val preprocess: (String) -> String = { it },
    )

    private var session: OrtSession? = null
    private var tokenizer: BertWordPieceTokenizer? = null
    @Volatile private var disabled = false
    @Volatile private var loaded = false

    fun isWarmedUp(): Boolean = loaded && session != null

    @Synchronized
    private fun ensureLoaded(): Boolean {
        if (loaded) return session != null
        loaded = true
        return try {
            val tok = BertWordPieceTokenizer.fromAssets(context, config.assetDir)
            val modelPath = ensureOnDisk(config.assetDir, MODEL_FILE).absolutePath
            val opts = OrtSessionOptionsFactory.lowMemory()
            tokenizer = tok
            session = OrtEnvironment.getEnvironment().createSession(modelPath, opts)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "turn detector disabled for ${config.assetDir} (load failed): ${e.message}")
            disabled = true
            false
        }
    }

    override fun pEnd(text: String): Float {
        if (disabled || text.isBlank()) return SemanticTurnDetector.NO_OPINION
        if (!ensureLoaded()) return SemanticTurnDetector.NO_OPINION
        val sess = session ?: return SemanticTurnDetector.NO_OPINION
        val tok = tokenizer ?: return SemanticTurnDetector.NO_OPINION

        var inputIds: OnnxTensor? = null
        var attentionMask: OnnxTensor? = null
        return try {
            // Per-language preprocess (VI: ALL-CAPS -> cased+punct; EN/ZH: identity), then classify.
            val input = config.preprocess(text)
            val enc = tok.encode(input, config.maxLen)
            inputIds = longTensor(enc.inputIds)
            attentionMask = longTensor(enc.attentionMask)
            sess.run(mapOf("input_ids" to inputIds, "attention_mask" to attentionMask)).use { result ->
                val logits = (result[0] as OnnxTensor).floatBuffer
                // logits shape [1, 2] -> softmax -> P(label 1 = End-of-Turn)
                softmaxLabel1(logits.get(0), logits.get(1))
            }
        } catch (e: Throwable) {
            Log.w(TAG, "turn detector inference failed: ${e.message}")
            SemanticTurnDetector.NO_OPINION
        } finally {
            inputIds?.close()
            attentionMask?.close()
        }
    }

    /** Prime ORT arena so the first real turn is off the cold path (mirrors OnnxTranslator.warmUp). */
    fun warmUp() {
        runCatching { pEnd(config.warmUpText) }
    }

    /**
     * Free the ONNX session (~130MB native); [pEnd] lazily reloads on next use. Used to keep only
     * the active-source detector resident so a multi-language device doesn't hold several DistilBERT
     * sessions at once (OOM on low-RAM phones).
     *
     * Contract: the caller MUST NOT release a detector an active streaming session is using — an
     * in-flight [pEnd] holds the native session and is not synchronized against this. Only release
     * detectors for languages that are not the active source.
     */
    @Synchronized
    fun release() {
        if (!loaded && session == null) return
        runCatching { session?.close() }
        session = null
        tokenizer = null
        loaded = false
        disabled = false
    }

    /**
     * Only the detector model asset is required. Any preprocess (e.g. the VI capu restorer) is an
     * optional quality boost and is failure-safe (degrades to passthrough when its model is absent),
     * so the detector must still run without it.
     */
    fun isAvailable(): Boolean =
        runCatching { context.assets.list(config.assetDir)?.contains(MODEL_FILE) == true }.getOrDefault(false)

    private fun longTensor(data: LongArray): OnnxTensor =
        OnnxTensor.createTensor(
            OrtEnvironment.getEnvironment(),
            LongBuffer.wrap(data),
            longArrayOf(1, data.size.toLong()),
        )

    private fun softmaxLabel1(l0: Float, l1: Float): Float {
        val m = maxOf(l0, l1)
        val e0 = Math.exp((l0 - m).toDouble())
        val e1 = Math.exp((l1 - m).toDouble())
        return (e1 / (e0 + e1)).toFloat()
    }

    private fun ensureOnDisk(dir: String, fileName: String): File {
        val destDir = File(context.filesDir, dir)
        if (!destDir.exists()) destDir.mkdirs()
        val destFile = File(destDir, fileName)
        // Guard theo size asset (marker .ver) — copy-if-missing để model stale sống mãi
        // trong filesDir khi asset đổi (cùng bug đã sửa ở OnnxTranslator).
        val assetSize = context.assets.open("$dir/$fileName").use { it.available().toLong() }
        val ver = File(destDir, "$fileName.ver")
        val needCopy = !destFile.exists() ||
            ver.takeIf { it.exists() }?.runCatching { readText().toLong() }?.getOrNull() != assetSize
        if (needCopy) {
            context.assets.open("$dir/$fileName").use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            }
            ver.writeText(assetSize.toString())
        }
        return destFile
    }

    companion object {
        private const val TAG = "NamoTurnDetector"
        private const val MODEL_FILE = "model_int8.onnx"

        /** VI: NeMo ASR is ALL-CAPS/no-punct, so restore to cased+punct before the cased model. */
        fun forVietnamese(
            context: Context,
            restorer: VibertCapuRestorer = VibertCapuRestorer(context),
        ): NamoTurnDetector = NamoTurnDetector(
            context,
            Config(
                assetDir = "models/turn_detector/vi",
                warmUpText = "XIN CHÀO BẠN KHỎE KHÔNG", // CAPS to exercise the restore+classify chain
                preprocess = restorer::restore,
            ),
        )

        /** EN: NeMo fast-conformer emits lowercase/no-punct; no restorer available -> identity. */
        fun forEnglish(context: Context): NamoTurnDetector = NamoTurnDetector(
            context,
            Config(
                assetDir = "models/turn_detector/en",
                warmUpText = "hello how are you doing today",
            ),
        )

        /** ZH: zipformer emits characters/no-punct (no case); no restorer -> identity. */
        fun forChinese(context: Context): NamoTurnDetector = NamoTurnDetector(
            context,
            Config(
                assetDir = "models/turn_detector/zh",
                warmUpText = "你好吗最近怎么样",
            ),
        )
    }
}
