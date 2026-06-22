package com.example.translationapp.engine

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.translationapp.BuildConfig
import org.json.JSONObject
import java.io.File
import java.nio.LongBuffer
import java.security.MessageDigest

/**
 * High-performance MT Engine using OPUS-MT (Marian) with ONNX Runtime.
 * Implements the autoregressive decoding loop using Encoder and Decoder models.
 *
 * Author: abcdefya <anh.dothe47@gmail.com> — OPUS-MT engine + quantized ONNX models.
 */
class OnnxTranslator(private val context: Context) : Translator, AutoCloseable {

    private var env: OrtEnvironment? = null
    private val sessions = mutableMapOf<Pair<Lang, Lang>, ModelSet>()
    private val tokenizers = mutableMapOf<Pair<Lang, Lang>, SimpleTokenizer>()

    @Synchronized
    fun isWarmedUp(src: Lang, tgt: Lang): Boolean {
        val flow = SupportedFlow.from(src, tgt) ?: return false
        return when (flow) {
            SupportedFlow.VI_TO_ZH -> sessions.containsKey(Lang.VI to Lang.EN) && sessions.containsKey(Lang.EN to Lang.ZH)
            SupportedFlow.ZH_TO_VI -> sessions.containsKey(Lang.ZH to Lang.EN) && sessions.containsKey(Lang.EN to Lang.VI)
            else -> sessions.containsKey(src to tgt)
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
        val decoder: OrtSession
    ) : AutoCloseable {
        override fun close() {
            encoder.close()
            decoder.close()
        }
    }

    private fun getModelDir(src: Lang, tgt: Lang) =
        "models/mt/${src.name.lowercase()}_${tgt.name.lowercase()}"

    @Synchronized
    private fun ensureLoaded(src: Lang, tgt: Lang) {
        val key = src to tgt
        if (sessions.containsKey(key)) return

        val dir = getModelDir(src, tgt)
        val opts = OrtSessionOptionsFactory.lowMemory()

        sessions[key] = ModelSet(
            encoder = getEnv().createSession(ensureOnDisk(dir, "encoder_model.onnx").absolutePath, opts),
            decoder = getEnv().createSession(ensureOnDisk(dir, "decoder_model.onnx").absolutePath, opts)
        )

        tokenizers[key] = SimpleTokenizer(context, dir)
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

    private fun translateDirect(text: String, src: Lang, tgt: Lang): MtResult {
        val t0 = System.currentTimeMillis()
        try {
            ensureLoaded(src, tgt)
            val models = sessions[src to tgt]!!
            val tokenizer = tokenizers[src to tgt]!!

            // 0. Normalize input
            var normalizedInput = java.text.Normalizer.normalize(text.trim(), java.text.Normalizer.Form.NFC)
            if (normalizedInput.isEmpty()) return MtResult("", 0)
            // ASR tiếng Việt (zipformer) trả text VIẾT HOA toàn bộ; vocab OPUS-MT là
            // SentencePiece chữ thường -> input toàn HOA bị tách thành <unk> -> dịch sai bét.
            // Hạ về chữ thường khi input toàn HOA (KHÔNG đụng text mixed-case của Whisper EN).
            if (normalizedInput.any(Char::isLetter) && normalizedInput == normalizedInput.uppercase()) {
                normalizedInput = normalizedInput.lowercase()
            }

            // 1. Tokenize with the model's own target prefix (from config.json; "" for
            //    single-pair models like the base en-vi / vi-en / en-zh / zh-en).
            val inputIds = tokenizer.encode(tokenizer.prefix + normalizedInput)
            val attentionMask = LongArray(inputIds.size) { 1L }
            if (BuildConfig.DEBUG && Log.isLoggable("MtDebug", Log.DEBUG)) {
                Log.d("MtDebug", "$src->$tgt in=\"$normalizedInput\" tok=[${tokenizer.tokensOf(inputIds)}]")
            }

            // 2. Encoder
            val encoderInputIds = createLongTensor(inputIds)
            val encoderMask = createLongTensor(attentionMask)
            val encoderInput = mapOf("input_ids" to encoderInputIds, "attention_mask" to encoderMask)
            
            val encoderOutputs = models.encoder.run(encoderInput)
            val encoderHiddenStates = encoderOutputs.get(0) as OnnxTensor

            // 3. Decoding Loop (Greedy Search)
            val maxLen = 128
            val decodedIds = mutableListOf<Long>()
            var currentDecodedIds = longArrayOf(tokenizer.startTokenId)

            for (i in 0 until maxLen) {
                val decoderInputIds = createLongTensor(currentDecodedIds)
                val decoderInput = mutableMapOf<String, ai.onnxruntime.OnnxTensorLike>()
                decoderInput["input_ids"] = decoderInputIds
                decoderInput["encoder_hidden_states"] = encoderHiddenStates
                decoderInput["encoder_attention_mask"] = encoderMask
                
                models.decoder.run(decoderInput).use { result ->
                    val logits = result.get(0) as OnnxTensor
                    val nextToken = getArgMax(logits)

                    decoderInputIds.close()

                    if (nextToken == tokenizer.eosTokenId) break
                    // Avoid stuck loops (Marian models sometimes predict start/pad token again)
                    if (nextToken == tokenizer.startTokenId && i > 0) break
                    
                    decodedIds.add(nextToken)
                    currentDecodedIds = currentDecodedIds + nextToken
                }
            }
            
            // Cleanup
            encoderOutputs.close()
            encoderInputIds.close()
            encoderMask.close()

            if (BuildConfig.DEBUG && Log.isLoggable("MtDebug", Log.DEBUG)) {
                Log.d("MtDebug", "$src->$tgt out=[${tokenizer.tokensOf(decodedIds.toLongArray())}]")
            }
            var outText = tokenizer.decode(decodedIds.toLongArray())
            // Marian decode chèn space giữa các piece. Tiếng Trung không dùng space giữa
            // chữ Hán -> bỏ space giữa 2 ký tự CJK liền nhau (giữ space quanh chữ Latin/số).
            if (tgt == Lang.ZH) outText = stripCjkSpaces(outText)
            return MtResult(outText, System.currentTimeMillis() - t0)

        } catch (e: Exception) {
            // Đừng trả "Error: ..." như text dịch: chuỗi đó sẽ bị TTS ĐỌC THÀNH TIẾNG,
            // và ở flow pivot thì chặng 2 còn đem "Error: ..." đi dịch tiếp.
            Log.e("MtDebug", "translate $src->$tgt failed", e)
            throw IllegalStateException("MT $src->$tgt failed: ${e.message}", e)
        }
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

    private fun getArgMax(logits: OnnxTensor): Long {
        val floatData = logits.floatBuffer
        val shape = logits.info.shape
        // logits shape is [batch, seq_len, vocab_size]
        val batchSize = shape[0].toInt()
        val seqLen = shape[1].toInt()
        val vocabSize = shape[2].toInt()
        
        val lastPos = seqLen - 1
        var maxIdx = 0
        var maxVal = Float.NEGATIVE_INFINITY
        
        val offset = lastPos * vocabSize
        for (i in 0 until vocabSize) {
            val v = floatData.get(offset + i)
            if (v > maxVal) {
                maxVal = v
                maxIdx = i
            }
        }
        return maxIdx.toLong()
    }

    private fun ensureOnDisk(dir: String, fileName: String): File {
        val destDir = File(context.filesDir, dir)
        if (!destDir.exists()) destDir.mkdirs()

        val destFile = File(destDir, fileName)
        // Re-exported models can keep the same byte size. Hash avoids stale filesDir assets.
        val assetPath = "$dir/$fileName"
        val assetFingerprint = assetFingerprint(assetPath)
        val ver = File(destDir, "$fileName.ver")
        val needCopy = !destFile.exists() ||
            ver.takeIf { it.exists() }?.readText() != assetFingerprint
        if (needCopy) {
            context.assets.open(assetPath).use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            ver.writeText(assetFingerprint)
        }
        return destFile
    }

    private fun assetFingerprint(assetPath: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = 0L
        context.assets.open(assetPath).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                size += read
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return "$size:$hash"
    }

    /**
     * Có đủ asset cho flow (src,tgt) để warm-up không. Pivot (VI↔ZH) cần đủ asset của
     * CẢ HAI chặng (vd VI→ZH cần vi_en + en_zh).
     */
    fun canWarmUp(src: Lang, tgt: Lang): Boolean {
        val flow = SupportedFlow.from(src, tgt) ?: return false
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

    fun releaseExcept(flows: Collection<SupportedFlow>) {
        val keep = flows.flatMap { legsFor(it) }.toSet()
        val victims = sessions.keys.filter { it !in keep }
        victims.forEach { key ->
            sessions.remove(key)?.close()
            tokenizers.remove(key)
        }
        if (sessions.isEmpty()) {
            env?.close()
            env = null
        }
    }

    fun warmUp(src: Lang, tgt: Lang) {
        val flow = SupportedFlow.from(src, tgt) ?: return
        when (flow) {
            SupportedFlow.VI_TO_ZH -> {
                ensureLoaded(Lang.VI, Lang.EN)
                ensureLoaded(Lang.EN, Lang.ZH)
                runCatching { translateDirect(WARM_UP_TEXT, Lang.VI, Lang.EN) }
                runCatching { translateDirect(WARM_UP_TEXT, Lang.EN, Lang.ZH) }
            }
            SupportedFlow.ZH_TO_VI -> {
                ensureLoaded(Lang.ZH, Lang.EN)
                ensureLoaded(Lang.EN, Lang.VI)
                runCatching { translateDirect(WARM_UP_TEXT, Lang.ZH, Lang.EN) }
                runCatching { translateDirect(WARM_UP_TEXT, Lang.EN, Lang.VI) }
            }
            else -> {
                ensureLoaded(src, tgt)
                runCatching { translateDirect(WARM_UP_TEXT, src, tgt) }
            }
        }
    }

    override fun close() {
        sessions.values.forEach { it.close() }
        env?.close()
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
        var startTokenId: Long = 0
        var eosTokenId: Long = 0
        /** Target-lang prefix (vd ">>vie<< ") cho model đa-đích; "" cho model 1 cặp. */
        var prefix: String = ""

        init {
            val vocabJson = context.assets.open("$dir/vocab.json").use { it.bufferedReader().readText() }
            val vocabObj = JSONObject(vocabJson)
            vocabObj.keys().forEach { key ->
                val id = vocabObj.getLong(key)
                vocab[key] = id
                invVocab[id] = key
            }

            val configJson = context.assets.open("$dir/config.json").use { it.bufferedReader().readText() }
            val configObj = JSONObject(configJson)
            startTokenId = configObj.optLong("decoder_start_token_id", 0)
            eosTokenId = configObj.optLong("eos_token_id", 0)
            prefix = configObj.optString("prefix", "")
        }

        /**
         * Greedy longest-prefix match subword tokenization
         */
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

            // Normal text processing: replace spaces and ensure leading space
            val normalized = input.replace(" ", "\u2581")
            val finalInput = if (normalized.startsWith("\u2581")) normalized else "\u2581" + normalized
            
            var pos = 0
            while (pos < finalInput.length) {
                var found = false
                for (len in Math.min(finalInput.length - pos, 32) downTo 1) {
                    val sub = finalInput.substring(pos, pos + len)
                    if (vocab.containsKey(sub)) {
                        ids.add(vocab[sub]!!)
                        pos += len
                        found = true
                        break
                    }
                }
                if (!found) {
                    ids.add(1L) // <unk>
                    pos++
                }
            }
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
                .replace(Regex("\\s+"), " ")              // g\u1ed9p space th\u1eeba
                .replace(Regex(" +([.,!?;:%)\\]}\u00bb\u2026])"), "$1") // b\u1ecf space tr\u01b0\u1edbc d\u1ea5u c\u00e2u
                .replace(Regex(" n't\\b"), "n't")         // ca n't -> can't, wo n't -> won't, do n't -> don't (Moses tách "n't")
                .replace(Regex(" +'"), "'")               // It 's -> It's, don 't -> don't
                .replace(Regex("([(\\[{\u00ab]) +"), "$1")     // b\u1ecf space sau d\u1ea5u m\u1edf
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
