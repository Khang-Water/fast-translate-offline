package com.example.translationapp.engine

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.translationapp.BuildConfig
import org.json.JSONObject
import java.nio.LongBuffer

/**
 * High-performance MT Engine using OPUS-MT (Marian) with ONNX Runtime.
 * Implements the autoregressive decoding loop using Encoder and Decoder models.
 *
 * Author: abcdefya <anh.dothe47@gmail.com> — OPUS-MT engine + quantized ONNX models.
 */
class OnnxTranslator(private val context: Context) : Translator, AutoCloseable {

    private var env: OrtEnvironment? = null
    private val sessions = mutableMapOf<Pair<Lang, Lang>, ModelSet>()
    private val warmedPairs = mutableSetOf<Pair<Lang, Lang>>()
    private val tokenizers = mutableMapOf<Pair<Lang, Lang>, SimpleTokenizer>()

    private var decoderBuffer: LongBuffer? = null
    private var decoderCapacity = 0

    @Synchronized
    fun isWarmedUp(src: Lang, tgt: Lang): Boolean {
        if (src == tgt) return true
        val flow = SupportedFlow.from(src, tgt) ?: return (src to tgt) in warmedPairs
        return when (flow) {
            SupportedFlow.VI_TO_ZH -> (Lang.VI to Lang.EN) in warmedPairs && (Lang.EN to Lang.ZH) in warmedPairs
            SupportedFlow.ZH_TO_VI -> (Lang.ZH to Lang.EN) in warmedPairs && (Lang.EN to Lang.VI) in warmedPairs
            else -> (src to tgt) in warmedPairs
        }
    }

    @Synchronized
    private fun getEnv(): OrtEnvironment {
        if (env == null) {
            env = OrtEnvironment.getEnvironment()
        }
        return env!!
    }

    private class ModelSet(
        val encoder: OrtSession,
        val decoder: OrtSession,
        private val options: OrtSession.SessionOptions,
    ) : AutoCloseable {
        override fun close() {
            try {
                encoder.close()
            } finally {
                try {
                    decoder.close()
                } finally {
                    options.close()
                }
            }
        }
    }

    private fun getModelDir(src: Lang, tgt: Lang) =
        "models/mt/${src.name.lowercase()}_${tgt.name.lowercase()}"

    @Synchronized
    private fun ensureLoaded(src: Lang, tgt: Lang) {
        val key = src to tgt
        if (sessions.containsKey(key)) return

        val dir = getModelDir(src, tgt)
        val tokenizer = SimpleTokenizer(context, dir)
        val opts = OrtSessionOptionsFactory.lowMemory()
        var encoder: OrtSession? = null
        val models = try {
            val loadedEncoder = getEnv().createSession(
                OnnxAssets.ensureOnDisk(context, dir, "encoder_model.onnx").absolutePath,
                opts,
            )
            encoder = loadedEncoder
            val decoder = getEnv().createSession(
                OnnxAssets.ensureOnDisk(context, dir, "decoder_model.onnx").absolutePath,
                opts,
            )
            ModelSet(loadedEncoder, decoder, opts)
        } catch (error: Throwable) {
            encoder?.close()
            opts.close()
            throw error
        }
        sessions[key] = models
        tokenizers[key] = tokenizer
    }

    /**
     * Dịch (src,tgt). VI↔ZH không có model trực tiếp -> pivot qua tiếng Anh:
     *   VI→ZH = VI→EN rồi EN→ZH ; ZH→VI = ZH→EN rồi EN→VI.
     * Các cặp trực tiếp (en_vi, vi_en, en_zh, zh_en) gọi thẳng translateDirect.
     */
    override fun translate(text: String, src: Lang, tgt: Lang): MtResult = when (SupportedFlow.from(src, tgt)) {
        SupportedFlow.VI_TO_ZH -> pivot(text, Lang.VI, Lang.EN, Lang.ZH)
        SupportedFlow.ZH_TO_VI -> pivot(text, Lang.ZH, Lang.EN, Lang.VI)
        else -> translateDirect(text, src, tgt)
    }

    /** Pivot 2 chặng qua [mid]. Latency = tổng 2 chặng. */
    private fun pivot(text: String, src: Lang, mid: Lang, tgt: Lang): MtResult {
        val leg1 = translateDirect(text, src, mid)
        val leg2 = translateDirect(leg1.text, mid, tgt)
        return MtResult(leg2.text, leg1.latencyMs + leg2.latencyMs)
    }

    @Synchronized
    private fun translateDirect(text: String, src: Lang, tgt: Lang): MtResult {
        val t0 = System.currentTimeMillis()
        try {
            ensureLoaded(src, tgt)
            val models = sessions[src to tgt]!!
            val tokenizer = tokenizers[src to tgt]!!

            var normalizedInput = java.text.Normalizer.normalize(text.trim(), java.text.Normalizer.Form.NFC)
            if (normalizedInput.isEmpty()) return MtResult("", 0)
            if (normalizedInput.any(Char::isLetter) && normalizedInput == normalizedInput.uppercase()) {
                normalizedInput = normalizedInput.lowercase()
            }

            val inputIds = tokenizer.encode(tokenizer.prefix + normalizedInput)
            val attentionMask = LongArray(inputIds.size) { 1L }
            if (BuildConfig.DEBUG && Log.isLoggable("MtDebug", Log.DEBUG)) {
                Log.d("MtDebug", "$src->$tgt in=\"$normalizedInput\" tok=[${tokenizer.tokensOf(inputIds)}]")
            }

            val maxLen = 128
            val decodedIds = mutableListOf<Long>()
            val currentDecodedIds = LongArray(maxLen + 1)
            currentDecodedIds[0] = tokenizer.startTokenId
            var decodedLen = 1

            val vocabSize = tokenizer.vocabSize
            ensureDecoderBuffer(maxLen + 1)

            createLongTensor(inputIds).use { encoderInputIds ->
                createLongTensor(attentionMask).use { encoderMask ->
                    models.encoder.run(
                        mapOf("input_ids" to encoderInputIds, "attention_mask" to encoderMask),
                    ).use { encoderOutputs ->
                        val encoderHiddenStates = encoderOutputs.get(0) as OnnxTensor
                        for (i in 0 until maxLen) {
                            var shouldStop = false
                            createLongTensorView(currentDecodedIds, decodedLen).use { decoderInputIds ->
                                models.decoder.run(
                                    mapOf(
                                        "input_ids" to decoderInputIds,
                                        "encoder_hidden_states" to encoderHiddenStates,
                                        "encoder_attention_mask" to encoderMask,
                                    ),
                                ).use { result ->
                                    val logits = result.get(0) as OnnxTensor
                                    val nextToken = getArgMaxFast(logits, vocabSize).toLong()
                                    shouldStop = nextToken == tokenizer.eosTokenId ||
                                        (nextToken == tokenizer.startTokenId && i > 0)
                                    if (!shouldStop) {
                                        decodedIds.add(nextToken)
                                        currentDecodedIds[decodedLen] = nextToken
                                        decodedLen++
                                    }
                                }
                            }
                            if (shouldStop) break
                        }
                    }
                }
            }

            if (BuildConfig.DEBUG && Log.isLoggable("MtDebug", Log.DEBUG)) {
                Log.d("MtDebug", "$src->$tgt out=[${tokenizer.tokensOf(decodedIds.toLongArray())}]")
            }
            var outText = tokenizer.decode(decodedIds.toLongArray())
            if (tgt == Lang.ZH) outText = stripCjkSpaces(outText)
            warmedPairs += src to tgt
            return MtResult(outText, System.currentTimeMillis() - t0)

        } catch (e: Exception) {
            Log.e("MtDebug", "translate $src->$tgt failed", e)
            throw IllegalStateException("MT $src->$tgt failed: ${e.message}", e)
        }
    }

    private fun ensureDecoderBuffer(capacity: Int) {
        if (decoderCapacity < capacity) {
            decoderBuffer = LongBuffer.allocate(capacity)
            decoderCapacity = capacity
        }
    }

    private fun createLongTensorView(array: LongArray, length: Int): OnnxTensor {
        val buf = decoderBuffer!!
        buf.clear()
        for (i in 0 until length) {
            buf.put(array[i])
        }
        buf.flip()
        return OnnxTensor.createTensor(getEnv(), buf, longArrayOf(1, length.toLong()))
    }

    private fun getArgMaxFast(logits: OnnxTensor, vocabSize: Int): Int {
        val floatData = logits.floatBuffer
        val shape = logits.info.shape
        val lastPos = (shape[1].toInt() - 1) * vocabSize
        var maxIdx = 0
        var maxVal = Float.NEGATIVE_INFINITY
        for (i in 0 until vocabSize) {
            val v = floatData.get(lastPos + i)
            if (v > maxVal) {
                maxVal = v
                maxIdx = i
            }
        }
        return maxIdx
    }

    private fun createLongTensor(data: LongArray): OnnxTensor {
        val shape = longArrayOf(1, data.size.toLong())
        return OnnxTensor.createTensor(getEnv(), LongBuffer.wrap(data), shape)
    }

    private fun stripCjkSpaces(s: String): String {
        val sb = StringBuilder(s.length)
        for (i in s.indices) {
            val c = s[i]
            if (c == ' ') {
                val prev = sb.lastOrNull()
                val next = s.getOrNull(i + 1)
                if (prev != null && next != null && isCjk(prev) && isCjk(next)) continue
            }
            sb.append(c)
        }
        return sb.toString()
    }

    private fun isCjk(c: Char): Boolean =
        c.code in 0x4E00..0x9FFF || c.code in 0x3400..0x4DBF || c.code in 0xF900..0xFAFF

    /**
     * Có đủ asset cho flow (src,tgt) để warm-up không. Pivot (VI↔ZH) cần đủ asset của
     * CẢ HAI chặng (vd VI→ZH cần vi_en + en_zh).
     */
    fun canWarmUp(src: Lang, tgt: Lang): Boolean {
        if (src == tgt) return true
        val flow = SupportedFlow.from(src, tgt) ?: return dirHasAssets(src, tgt)
        return legsFor(flow).all { (s, t) -> dirHasAssets(s, t) }
    }

    /** Các chặng model thật của một flow (1 chặng cho trực tiếp, 2 cho pivot). */
    private fun legsFor(flow: SupportedFlow): List<Pair<Lang, Lang>> = when (flow) {
        SupportedFlow.VI_TO_ZH -> listOf(Lang.VI to Lang.EN, Lang.EN to Lang.ZH)
        SupportedFlow.ZH_TO_VI -> listOf(Lang.ZH to Lang.EN, Lang.EN to Lang.VI)
        else -> listOf(flow.src to flow.tgt)
    }

    private fun dirHasAssets(src: Lang, tgt: Lang): Boolean {
        val files = context.assets.list(getModelDir(src, tgt))?.toSet() ?: return false
        return REQUIRED_MT_ASSETS.all { it in files }
    }

    /**
     * Nạp trước encoder/decoder + tokenizer (copy assets->disk + tạo OrtSession) và chạy 1
     * lượt dịch "mồi" để prime ONNX Runtime arena -> lượt dịch segment ĐẦU khi nói không
     * gánh chi phí lần-đầu. Chạy ở thread nền. Bỏ kết quả.
     */
    @Synchronized
    fun releaseExcept(flow: SupportedFlow) = releaseExcept(listOf(flow))

    @Synchronized
    fun releaseExcept(flows: Collection<SupportedFlow>) {
        val keep = flows.flatMap { legsFor(it) }.toSet()
        val victims = sessions.keys.filter { it !in keep }
        victims.forEach { key ->
            sessions.remove(key)?.close()
            warmedPairs.remove(key)
            tokenizers.remove(key)
        }
        if (sessions.isEmpty()) {
            env?.close()
            env = null
        }
    }

    @Synchronized
    fun warmUp(src: Lang, tgt: Lang) {
        if (src == tgt) return
        val flow = SupportedFlow.from(src, tgt)
        if (flow == null) {
            ensureLoaded(src, tgt)
            translateDirect(WARM_UP_TEXT, src, tgt)
            return
        }
        when (flow) {
            SupportedFlow.VI_TO_ZH -> {
                ensureLoaded(Lang.VI, Lang.EN)
                ensureLoaded(Lang.EN, Lang.ZH)
                translateDirect(WARM_UP_TEXT, Lang.VI, Lang.EN)
                translateDirect(WARM_UP_TEXT, Lang.EN, Lang.ZH)
            }
            SupportedFlow.ZH_TO_VI -> {
                ensureLoaded(Lang.ZH, Lang.EN)
                ensureLoaded(Lang.EN, Lang.VI)
                translateDirect(WARM_UP_TEXT, Lang.ZH, Lang.EN)
                translateDirect(WARM_UP_TEXT, Lang.EN, Lang.VI)
            }
            else -> {
                ensureLoaded(src, tgt)
                translateDirect(WARM_UP_TEXT, src, tgt)
            }
        }
    }

    @Synchronized
    override fun close() {
        sessions.values.forEach { it.close() }
        sessions.clear()
        warmedPairs.clear()
        tokenizers.clear()
        env?.close()
        env = null
    }

    private companion object {
        private const val WARM_UP_TEXT = "hello"
        private val REQUIRED_MT_ASSETS = setOf(
            "encoder_model.onnx",
            "decoder_model.onnx",
            "vocab.json",
            "config.json",
        )
    }

    /**
     * Simple Greedy Subword Tokenizer (SentencePiece-like)
     */
    private class SimpleTokenizer(context: Context, dir: String) {
        private val vocab = mutableMapOf<String, Long>()
        private val invVocab = mutableMapOf<Long, String>()
        private val sourceTokenizer: SentencePieceUnigram
        val vocabSize: Int
        var startTokenId: Long = 0
        var eosTokenId: Long = 0
        var prefix: String = ""

        init {
            val vocabJson = context.assets.open("$dir/vocab.json").use { it.bufferedReader().readText() }
            val vocabObj = JSONObject(vocabJson)
            vocabObj.keys().forEach { key ->
                val id = vocabObj.getLong(key)
                vocab[key] = id
                invVocab[id] = key
            }
            vocabSize = vocab.size
            sourceTokenizer = context.assets.open("$dir/source_spm.tsv").bufferedReader().useLines {
                SentencePieceUnigram.load(it, vocab["<unk>"] ?: 1L, vocab)
            }

            val configJson = context.assets.open("$dir/config.json").use { it.bufferedReader().readText() }
            val configObj = JSONObject(configJson)
            startTokenId = configObj.optLong("decoder_start_token_id", 0)
            eosTokenId = configObj.optLong("eos_token_id", 0)
            prefix = configObj.optString("prefix", "")
        }

        /** Exact Marian source SentencePiece unigram tokenization. */
        fun encode(text: String): LongArray {
            val ids = mutableListOf<Long>()
            var input = text
            
            // Marian models with multiple target languages use prefixes like ">>vie<< "
            // These should NOT have a leading space before them.
            if (input.startsWith(">>")) {
                val endIdx = input.indexOf("<<")
                if (endIdx != -1) {
                    val tag = input.substring(0, endIdx + 2)
                    if (vocab.containsKey(tag)) {
                        ids.add(vocab[tag]!!)
                        input = input.substring(endIdx + 2).trimStart()
                    }
                }
            }

            sourceTokenizer.encode(input).forEach(ids::add)
            ids.add(eosTokenId)
            return ids.toLongArray()
        }

        /** DEBUG: token string của mỗi id (giữ nguyên special) để soi tokenizer. */
        fun tokensOf(ids: LongArray): String =
            ids.joinToString(" ") { (invVocab[it] ?: "?").let { t -> "$t($it)" } }

        fun decode(ids: LongArray): String {
            val sb = StringBuilder()
            for (id in ids) {
                val token = invVocab[id] ?: continue
                // Skip internal special tokens
                if (token == "</s>" || token == "<pad>" || token == "<unk>" || token.startsWith(">>")) continue
                sb.append(token)
            }
            // Detok: \u2581 -> space, r\u1ed3i d\u1ecdn kho\u1ea3ng tr\u1eafng do piece r\u1eddi (vd "\u2581It \u2581' s" v\u00e0
            // token \u2581 \u0111\u1ee9ng 1 m\u00ecnh) g\u00e2y ra -> "It 's sunny today ." => "It's sunny today."
            // Sai spacing l\u00e0m TTS ph\u00e1t \u00e2m l\u1ec7ch (\u0111\u1ecdc "It" r\u1ed3i "s").
            val detok = sb.toString()
                .replace("\u2581", " ")
                .replace(Regex("\\s+"), " ")
                .replace(Regex(" +([.,!?;:%)\\]}\u00bb\u2026])"), "$1")
                .replace(Regex(" n't\\b"), "n't")         // ca n't -> can't, wo n't -> won't
                .replace(Regex(" n\\'t\\b"), "n't")        // n 't -> n't (PhoMT finetuned)
                .replace(Regex(" +'"), "'")               // It 's -> It's
                .replace(Regex("\\bcan not\\b"), "can't")  // can not -> can't
                .replace(Regex("\\bwill not\\b"), "won't")
                .replace(Regex("\\bdo not\\b"), "don't")
                .replace(Regex("\\bis not\\b"), "isn't")
                .replace(Regex("\\bare not\\b"), "aren't")
                .replace(Regex("\\bwas not\\b"), "wasn't")
                .replace(Regex("\\bwere not\\b"), "weren't")
                .replace(Regex("\\bhave not\\b"), "haven't")
                .replace(Regex("\\bhas not\\b"), "hasn't")
                .replace(Regex("\\bhad not\\b"), "hadn't")
                .replace(Regex("\\bwould not\\b"), "wouldn't")
                .replace(Regex("\\bshould not\\b"), "shouldn't")
                .replace(Regex("\\bcould not\\b"), "couldn't")
                .replace(Regex("\\b([(\\[{\u00ab]) +"), "$1")
                .trim()
            return collapseImmediateDup(detok)
        }

        /**
         * B\u1ecf t\u1eeb/c\u1ee5m l\u1eb7p NGAY SAU (case-insensitive), k\u00e8m d\u1ea5u ph\u00e2n t\u00e1ch \u1edf gi\u1eefa.
         * Model finetune \u0111\u00f4i khi l\u1eb7p greeting (vd vi-en "xin ch\u00e0o" -> "Hello, hello.";
         * pivot sang ZH th\u00e0nh "\u4f60\u597d,\u4f60\u597d\u3002"). Kh\u00f4ng ph\u1ea3i bug app \u2014 beam search HF c\u0169ng l\u1eb7p.
         * L\u1eb7p l\u1ea1i t\u1edbi khi \u1ed5n \u0111\u1ecbnh \u0111\u1ec3 gom c\u1ea3 l\u1eb7p 3 l\u1ea7n.
         */
        private fun collapseImmediateDup(s: String): String {
            val re = Regex("(?i)(\\p{L}+)([\\s,;:\u3001\uff0c]+)\\1(?=\\P{L}|$)")
            var cur = s
            while (true) {
                val next = re.replace(cur) { it.groupValues[1] }
                if (next == cur) return cur
                cur = next
            }
        }
    }
}
