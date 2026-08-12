package com.example.translationapp.engine

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.LongBuffer

/**
 * Vietnamese capitalization + punctuation restorer (ViBERT GECToR sequence tagger).
 *
 * VI streaming ASR emits ALL-CAPS, no punctuation ("TÔI MUỐN ĐẶT MỘT PHÒNG"). The semantic
 * turn detector was trained on cased + punctuated text and is near-useless on raw ASR output,
 * so we restore case/punctuation first: lowercase -> GECToR 1-pass -> "Tôi muốn đặt một phòng".
 *
 * GECToR per-word edits (labels.txt): $KEEP, $TRANSFORM_CASE_CAPITAL/UPPER/LOWER, $APPEND_<x>.
 * Other labels (verb conjugation, CAPITAL_1, MERGE) are treated as KEEP — irrelevant for VI ASR.
 *
 * Failure-safe: any missing asset / load / inference error -> return the lowercased input
 * unchanged (the detector still gets reasonable text; worst case it just scores low).
 */
class VibertCapuRestorer(private val context: Context) : AutoCloseable {

    private var session: OrtSession? = null
    private var sessionOptions: OrtSession.SessionOptions? = null
    private val vocab = HashMap<String, Int>()
    private val verbForms = HashMap<String, String>()
    private var labels: List<String> = emptyList()
    private var unkId = 0
    private var clsId = 0
    private var sepId = 0
    @Volatile private var disabled = false
    @Volatile private var loaded = false
    private var cachedText: String? = null
    private var cachedInference: Inference? = null

    private data class Inference(val words: List<String>, val labels: List<String>)

    @Synchronized
    private fun ensureLoaded(): Boolean {
        if (loaded) return session != null
        loaded = true
        return try {
            context.assets.open("$ASSET_DIR/$VOCAB_FILE").bufferedReader().useLines { lines ->
                lines.forEachIndexed { idx, line -> vocab[line.trim()] = idx }
            }
            labels = context.assets.open("$ASSET_DIR/$LABELS_FILE").bufferedReader().readLines()
                .map { it.trim() }.filter { it.isNotEmpty() }
            context.assets.open("$ASSET_DIR/$VERB_FORMS_FILE").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val colon = line.lastIndexOf(':')
                    val underscore = line.lastIndexOf('_', colon)
                    if (colon > 0 && underscore in 1 until colon) {
                        val source = line.substring(0, underscore)
                        val target = line.substring(underscore + 1, colon)
                        val form = line.substring(colon + 1)
                        verbForms["$source:$form"] = target
                    }
                }
            }
            unkId = vocab["[UNK]"] ?: error("capu vocab missing [UNK]")
            clsId = vocab["[CLS]"] ?: error("capu vocab missing [CLS]")
            sepId = vocab["[SEP]"] ?: error("capu vocab missing [SEP]")
            val opts = OrtSessionOptionsFactory.lowMemory()
            val loadedSession = try {
                OrtEnvironment.getEnvironment().createSession(
                    OnnxAssets.ensureOnDisk(context, ASSET_DIR, MODEL_FILE).absolutePath,
                    opts,
                )
            } catch (error: Throwable) {
                opts.close()
                throw error
            }
            session = loadedSession
            sessionOptions = opts
            true
        } catch (e: Throwable) {
            Log.w(TAG, "capu restorer disabled (load failed): ${e.message}")
            disabled = true
            false
        }
    }

    fun isAvailable(): Boolean =
        runCatching { context.assets.list(ASSET_DIR)?.contains(MODEL_FILE) == true }.getOrDefault(false)

    @Synchronized
    fun isWarmedUp(): Boolean = loaded && session != null

    @Synchronized
    fun warmUp(): Boolean {
        if (!ensureLoaded()) return false
        val sess = session ?: return false
        val text = "xin chào bạn khỏe không"
        val inference = infer(text, sess) ?: return false
        cachedText = text
        cachedInference = inference
        return true
    }

    /** ALL-CAPS ASR text -> cased + punctuated text. Lowercases first (GECToR expects lowercase). */
    fun restore(asrText: String): String = restoreInternal(asrText, applyPunctuation = true)

    /**
     * Case restoration only: applies GECToR's $TRANSFORM_CASE_* edits but NOT the $APPEND_*
     * punctuation labels. ALL-CAPS ASR -> cased text with no added punctuation.
     */
    fun restoreCaseOnly(asrText: String): String = restoreInternal(asrText, applyPunctuation = false)

    @Synchronized
    private fun restoreInternal(asrText: String, applyPunctuation: Boolean): String {
        val lowered = asrText.lowercase()
        if (disabled || lowered.isBlank()) return lowered
        if (!ensureLoaded()) return lowered
        val sess = session ?: return lowered

        val inference = (if (cachedText == lowered) cachedInference else null)
            ?: (infer(lowered, sess)?.also {
                cachedText = lowered
                cachedInference = it
            })
            ?: return lowered
        return applyLabels(inference.words, inference.labels, applyPunctuation, verbForms)
    }

    private fun infer(lowered: String, sess: OrtSession): Inference? {
        val words = lowered.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null

        val ids = ArrayList<Long>(words.size * 2 + 2)
        val offsets = ArrayList<Long>(words.size)
        ids.add(clsId.toLong())
        for (w in words) {
            offsets.add(ids.size.toLong()) // index of this word's first subtoken (after [CLS])
            for (sub in wordPiece(w)) ids.add(sub.toLong())
        }
        ids.add(sepId.toLong())

        var inIds: OnnxTensor? = null
        var mask: OnnxTensor? = null
        var types: OnnxTensor? = null
        var offs: OnnxTensor? = null
        return try {
            val idArr = ids.toLongArray()
            inIds = longTensor(idArr, 1, idArr.size)
            mask = longTensor(LongArray(idArr.size) { 1L }, 1, idArr.size)
            types = longTensor(LongArray(idArr.size) { 0L }, 1, idArr.size)
            val offArr = offsets.toLongArray()
            offs = longTensor(offArr, 1, offArr.size)
            sess.run(
                mapOf(
                    "input_ids" to inIds,
                    "attention_mask" to mask,
                    "token_type_ids" to types,
                    "input_offsets" to offs,
                ),
            ).use { result ->
                val logits = result[0] as OnnxTensor
                val buf = logits.floatBuffer
                val numLabels = logits.info.shape[2].toInt() // [1, numWords, numLabels]
                val perWord = words.indices.map {
                    labels.getOrNull(argMax(buf, it * numLabels, numLabels)) ?: KEEP
                }
                Inference(words, perWord)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "capu inference failed: ${e.message}")
            null
        } finally {
            inIds?.close(); mask?.close(); types?.close(); offs?.close()
        }
    }

    private fun argMax(buf: java.nio.FloatBuffer, offset: Int, n: Int): Int {
        var best = 0
        var bestV = Float.NEGATIVE_INFINITY
        for (j in 0 until n) {
            val v = buf.get(offset + j)
            if (v > bestV) { bestV = v; best = j }
        }
        return best
    }

    private fun wordPiece(word: String): List<Int> {
        vocab[word]?.let { return listOf(it) }
        val ids = ArrayList<Int>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var cur: Int? = null
            while (start < end) {
                val piece = if (start > 0) "##" + word.substring(start, end) else word.substring(start, end)
                val id = vocab[piece]
                if (id != null) { cur = id; break }
                end--
            }
            if (cur == null) return listOf(unkId)
            ids.add(cur)
            start = end
        }
        return ids
    }

    private fun longTensor(data: LongArray, vararg shape: Int): OnnxTensor =
        OnnxTensor.createTensor(
            OrtEnvironment.getEnvironment(),
            LongBuffer.wrap(data),
            LongArray(shape.size) { shape[it].toLong() },
        )

    @Synchronized
    fun release() {
        try {
            session?.close()
        } finally {
            session = null
            sessionOptions?.close()
            sessionOptions = null
            loaded = false
            disabled = false
            cachedText = null
            cachedInference = null
        }
    }

    override fun close() = release()

    internal companion object {
        const val TAG = "VibertCapuRestorer"
        const val ASSET_DIR = "models/punctuation/vi"
        const val MODEL_FILE = "vibert-capu.int8.onnx"
        const val VOCAB_FILE = "vocab.txt"
        const val LABELS_FILE = "labels.txt"
        const val VERB_FORMS_FILE = "verb-form-vocab.txt"
        const val KEEP = "\$KEEP"
        const val CASE_CAPITAL = "\$TRANSFORM_CASE_CAPITAL"
        const val CASE_UPPER = "\$TRANSFORM_CASE_UPPER"
        const val CASE_LOWER = "\$TRANSFORM_CASE_LOWER"
        const val CASE_CAPITAL_1 = "\$TRANSFORM_CASE_CAPITAL_1"
        const val CASE_UPPER_MINUS_1 = "\$TRANSFORM_CASE_UPPER_-1"
        const val APPEND_PREFIX = "\$APPEND_"
        const val MERGE_SPACE = "\$MERGE_SPACE"
        const val VERB_VBN = "\$TRANSFORM_VERB_VB_VBN"
        const val VERB_VBC = "\$TRANSFORM_VERB_VB_VBC"
        val WHITESPACE = Regex("\\s+")
        val PUNCT = listOf(",", ".", "?", ":", "!", ";")

        // Số đọc chữ (thường, có dấu). Không bao giờ viết hoa giữa câu.
        val VI_NUMBER_WORDS = setOf(
            "không", "một", "mốt", "hai", "ba", "bốn", "tư", "năm", "lăm", "nhăm",
            "sáu", "bảy", "bẩy", "tám", "chín", "mười", "mươi", "trăm", "nghìn",
            "ngàn", "triệu", "tỷ", "tỉ", "linh", "lẻ",
        )
        // Từ xưng hô đứng trước tên thứ bậc ("anh Tư", "chị Hai", "cô Ba") -> giữ viết hoa.
        val VI_KINSHIP_TITLES = setOf(
            "anh", "chị", "em", "cô", "chú", "bác", "dì", "cậu", "mợ", "thím",
            "ông", "bà", "bé", "thằng", "con", "út",
        )
        val SENT_END = setOf('.', '!', '?')

        /** Áp nhãn GECToR (1 nhãn/từ) -> text. Tách riêng (companion) để test không cần ONNX/Context. */
        @androidx.annotation.VisibleForTesting
        fun applyLabels(
            words: List<String>,
            perWordLabels: List<String>,
            applyPunctuation: Boolean,
            verbForms: Map<String, String> = emptyMap(),
        ): String {
            val out = ArrayList<String>(words.size)
            var mergeNext = false
            for (i in words.indices) {
                val w = words[i]
                val label = perWordLabels.getOrNull(i) ?: KEEP
                // GECToR hay viết hoa nhầm số đọc chữ ("Bốn", "Không"...) giữa câu -> phá MT/ITN.
                // Số đọc chữ không bao giờ là danh từ riêng giữa câu, nên ép thường. Giữ lại khi:
                //  - đầu câu (sau . ! ? hoặc từ đầu tiên) — "Bốn người đến" hợp lệ.
                //  - tên thứ bậc sau từ xưng hô — "anh Tư", "chị Hai".
                val isCapLabel = label == CASE_CAPITAL || label == CASE_UPPER ||
                    label == CASE_CAPITAL_1 || label == CASE_UPPER_MINUS_1
                if (isCapLabel && w in VI_NUMBER_WORDS) {
                    val sentenceInitial = i == 0 || out.lastOrNull()?.trimEnd()?.lastOrNull() in SENT_END
                    val afterTitle = i > 0 && words[i - 1] in VI_KINSHIP_TITLES
                    if (!sentenceInitial && !afterTitle) {
                        if (mergeNext && out.isNotEmpty()) out[out.lastIndex] += w else out.add(w)
                        mergeNext = label == MERGE_SPACE
                        continue
                    }
                }
                val transformed = when {
                        label == CASE_CAPITAL -> w.substring(0, 1).uppercase() + w.substring(1)
                        label == CASE_UPPER -> w.uppercase()
                        label == CASE_LOWER -> w.lowercase()
                        label == CASE_CAPITAL_1 && w.length > 1 ->
                            w.substring(0, 1) + w.substring(1, 2).uppercase() + w.substring(2)
                        label == CASE_UPPER_MINUS_1 && w.length > 1 ->
                            w.dropLast(1).uppercase() + w.last()
                        // Punctuation labels only applied when requested; otherwise treated as $KEEP.
                        applyPunctuation && label.startsWith(APPEND_PREFIX) ->
                            w + " " + label.substring(APPEND_PREFIX.length)
                        label == VERB_VBN -> verbForms["$w:VB_VBN"] ?: w
                        label == VERB_VBC -> verbForms["$w:VB_VBC"] ?: w
                        else -> w // $KEEP + unsupported labels (+ $APPEND_* when case-only)
                    }
                if (mergeNext && out.isNotEmpty()) out[out.lastIndex] += transformed else out.add(transformed)
                mergeNext = label == MERGE_SPACE
            }
            var text = out.joinToString(" ")
            if (applyPunctuation) {
                for (p in PUNCT) text = text.replace(" $p", p)
            }
            return text
        }
    }
}
