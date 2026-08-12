package com.example.translationapp.engine

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.translationapp.pipeline.MtInputNormalizer
import org.json.JSONObject
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * On-device Vietnamese inverse text normalizer ("spoken -> written") backed by the
 * neural spoken-norm model (nguyenvulebinh/spoken-norm-taggen), exported to two
 * int8 ONNX graphs. Replaces the brittle rule-based VI path of [MtInputNormalizer]
 * for VI source text; the rules stay as the fallback.
 *
 * Architecture (validated against the PyTorch reference, see scripts/spoken_norm_export):
 *   1. SentencePiece-BPE encode the text  -> input_ids (<s> ... </s>)
 *   2. encoder.onnx -> per-token hidden states + a 3-way (O/B/I) tagging head
 *   3. argmax tagging -> group consecutive B(I)* runs into "spoken phrase" spans
 *   4. for each span, run decoder.onnx greedily (copy-attention fused in-graph,
 *      no KV cache) over just that span's encoder states -> written form
 *   5. splice: O-tagged tokens pass through literally; spans replaced by their output
 *
 * Lifecycle mirrors [OnnxTranslator]: lazy @Synchronized load, warmUp(), close().
 * normalize() never throws — on any failure it falls back to the rule-based path.
 */
class SpokenNormVi(private val context: Context) {

    private val dir = "models/norm/vi-spoken"

    private var env: OrtEnvironment? = null
    private var encoder: OrtSession? = null
    private var decoder: OrtSession? = null
    private var sessionOptions: OrtSession.SessionOptions? = null
    private var tokenizer: SpmBpeTokenizer? = null

    private var bos = 0L
    private var eos = 2L
    private var maxDecodeLen = 64
    private var noRepeat = 3

    @Synchronized
    fun isReady(): Boolean = encoder != null && decoder != null && tokenizer != null

    @Synchronized
    fun ensureLoaded() {
        if (isReady()) return
        val t0 = System.currentTimeMillis()
        val encFile = OnnxAssets.ensureOnDisk(context, dir, "encoder.onnx")
        val decFile = OnnxAssets.ensureOnDisk(context, dir, "decoder.onnx")

        val cfg = context.assets.open("$dir/config.json").use { JSONObject(String(it.readBytes())) }
        bos = cfg.optLong("bos_token_id", 0)
        eos = cfg.optLong("eos_token_id", 2)
        maxDecodeLen = cfg.optInt("max_decode_len", 64)
        noRepeat = cfg.optInt("no_repeat_ngram_size", 3)

        val loadedTokenizer = context.assets.open("$dir/spm_vocab.tsv").bufferedReader().useLines {
            SpmBpeTokenizer.load(it)
        }
        val e = OrtEnvironment.getEnvironment()
        val opts = OrtSessionOptionsFactory.lowMemory()
        var enc: OrtSession? = null
        var dec: OrtSession? = null
        try {
            enc = e.createSession(encFile.absolutePath, opts)
            dec = e.createSession(decFile.absolutePath, opts)
        } catch (failure: Throwable) {
            dec?.close()
            enc?.close()
            opts.close()
            throw failure
        }
        encoder = enc
        decoder = dec
        sessionOptions = opts
        tokenizer = loadedTokenizer
        env = e
        Log.i(TAG, "loaded spoken-norm in ${System.currentTimeMillis() - t0}ms")
    }

    @Synchronized
    fun warmUp(): Boolean =
        try {
            ensureLoaded()
            normalizeInternal("xin chào lúc ba giờ")
            true
        } catch (e: Exception) {
            Log.w(TAG, "warmUp failed; will fall back to rules", e)
            false
        }

    /** Normalize VI text. Never throws — falls back to the rule-based normalizer. */
    @Synchronized
    fun normalize(text: String): String {
        if (text.isBlank()) return text
        return try {
            ensureLoaded()
            val t0 = System.currentTimeMillis()
            val out = normalizeInternal(text)
            Log.i(TAG, "norm ${System.currentTimeMillis() - t0}ms: \"$text\" -> \"$out\"")
            out
        } catch (e: Exception) {
            Log.w(TAG, "spoken-norm failed; rule fallback for \"$text\"", e)
            MtInputNormalizer.normalizeForMt(text, Lang.VI)
        }
    }

    // --- core ---

    private fun normalizeInternal(text: String): String {
        val tok = tokenizer!!
        val e = env!!

        // VI streaming ASR (zipformer) emits ALL-CAPS; spoken-norm is cased -> lowercase
        // all-caps input (same guard as OnnxTranslator). Mixed case left as-is.
        var input = text.trim()
        if (input.any(Char::isLetter) && input == input.uppercase()) input = input.lowercase()

        val inputIds = tok.encode(input)
        val len = inputIds.size
        val maskArr = LongArray(len) { 1L }

        val hiddenAll: FloatArray
        val h: Int
        val tags: IntArray
        createLongTensor(e, inputIds).use { encIn ->
            createLongTensor(e, maskArr).use { encMask ->
                encoder!!.run(mapOf("input_ids" to encIn, "attention_mask" to encMask)).use { encOut ->
                    val hiddenT = encOut.get(0) as OnnxTensor
                    val tagT = encOut.get(1) as OnnxTensor
                    h = hiddenT.info.shape[2].toInt() // [1, L, H]
                    val hb = hiddenT.floatBuffer
                    hiddenAll = FloatArray(hb.remaining()).also { hb.get(it) }
                    tags = argmaxTagging(tagT)
                }
            }
        }
        val spanEndByStart = HashMap<Int, Int>()
        for ((s, en) in groupSpans(tags)) spanEndByStart[s] = en

        // walk subtoken positions: skip <s>/</s>; spans -> decoded text; else literal piece
        val items = ArrayList<Pair<Boolean, String>>() // (isNorm, value)
        var p = 0
        while (p < len) {
            val piece = tok.pieceOf(inputIds[p])
            if (piece == null || piece == "<s>" || piece == "</s>") {
                p++
                continue
            }
            val end = spanEndByStart[p]
            if (end != null) {
                val ids = decodeSpan(e, hiddenAll, h, p, end)
                items.add(true to tok.decodeIds(ids))
                p = end
            } else {
                items.add(false to piece)
                p++
            }
        }
        // reconstruct: literal piece runs -> DecodePieces; norm chunks inserted as words
        val result = ArrayList<String>()
        val litBuf = ArrayList<String>()
        for ((isNorm, v) in items) {
            if (!isNorm) {
                litBuf.add(v)
            } else {
                if (litBuf.isNotEmpty()) {
                    result.add(tok.decodePieces(litBuf)); litBuf.clear()
                }
                result.add(v)
            }
        }
        if (litBuf.isNotEmpty()) result.add(tok.decodePieces(litBuf))
        return result.filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Greedy decode one spoken-phrase span. hiddenAll is the flat [L*H] encoder output. */
    private fun decodeSpan(
        e: OrtEnvironment,
        hiddenAll: FloatArray,
        h: Int,
        start: Int,
        end: Int,
    ): List<Long> {
        val spanLen = end - start
        val spanFloats = FloatArray(spanLen * h)
        System.arraycopy(hiddenAll, start * h, spanFloats, 0, spanLen * h)
        val spanTensor = OnnxTensor.createTensor(
            e, FloatBuffer.wrap(spanFloats), longArrayOf(1, spanLen.toLong(), h.toLong())
        )
        val spanMask = createLongTensor(e, LongArray(spanLen) { 1L })

        val dec = ArrayList<Long>()
        dec.add(bos)
        val out = ArrayList<Long>()
        try {
            for (step in 0 until maxDecodeLen) {
                val inIds = createLongTensor(e, dec.toLongArray())
                val res = decoder!!.run(
                    mapOf(
                        "decoder_input_ids" to inIds,
                        "encoder_hidden_states" to spanTensor,
                        "encoder_attention_mask" to spanMask,
                    )
                )
                val next = try {
                    val logits = res.get(0) as OnnxTensor
                    argMaxLastPos(logits, bannedByNgram(dec, noRepeat))
                } finally {
                    res.close(); inIds.close()
                }
                if (next == eos) break
                out.add(next); dec.add(next)
            }
        } finally {
            spanTensor.close(); spanMask.close()
        }
        return out
    }

    /** Argmax over the final decoder position, skipping ngram-banned token ids. */
    private fun argMaxLastPos(logits: OnnxTensor, banned: Set<Long>): Long {
        val fb = logits.floatBuffer
        val shape = logits.info.shape // [1, T, V]
        val vocab = shape[2].toInt()
        val offset = (shape[1].toInt() - 1) * vocab
        var maxIdx = 0
        var maxVal = Float.NEGATIVE_INFINITY
        for (i in 0 until vocab) {
            if (banned.contains(i.toLong())) continue
            val v = fb.get(offset + i)
            if (v > maxVal) {
                maxVal = v; maxIdx = i
            }
        }
        return maxIdx.toLong()
    }

    private fun argmaxTagging(tag: OnnxTensor): IntArray {
        val fb = tag.floatBuffer
        val shape = tag.info.shape // [1, L, C]
        val L = shape[1].toInt()
        val c = shape[2].toInt()
        return IntArray(L) { i ->
            val base = i * c
            var best = 0
            var bestV = fb.get(base)
            for (k in 1 until c) {
                val v = fb.get(base + k)
                if (v > bestV) { bestV = v; best = k }
            }
            best
        }
    }

    private fun createLongTensor(e: OrtEnvironment, data: LongArray): OnnxTensor =
        OnnxTensor.createTensor(e, LongBuffer.wrap(data), longArrayOf(1, data.size.toLong()))

    @Synchronized
    fun close() {
        try {
            encoder?.close()
        } finally {
            encoder = null
            try {
                decoder?.close()
            } finally {
                decoder = null
                sessionOptions?.close()
                sessionOptions = null
                tokenizer = null
                env = null
            }
        }
    }

    internal companion object {
        const val TAG = "SpokenNormVi"

        /** Group consecutive tagging runs into spans: 1=B starts, 2=I continues, 0=O. */
        internal fun groupSpans(tags: IntArray): List<Pair<Int, Int>> {
            val spans = ArrayList<Pair<Int, Int>>()
            var i = 0
            val n = tags.size
            while (i < n) {
                if (tags[i] == 1) {
                    var j = i + 1
                    while (j < n && tags[j] == 2) j++
                    spans.add(i to j)
                    i = j
                } else {
                    i++
                }
            }
            return spans
        }

        /** HF no_repeat_ngram_size: tokens that would complete a repeated n-gram. */
        internal fun bannedByNgram(prev: List<Long>, n: Int): Set<Long> {
            if (n <= 0 || prev.size < n - 1) return emptySet()
            val banned = HashSet<Long>()
            val prefix = prev.subList(prev.size - (n - 1), prev.size)
            for (k in 0..prev.size - n) {
                var match = true
                for (m in 0 until n - 1) {
                    if (prev[k + m] != prefix[m]) { match = false; break }
                }
                if (match) banned.add(prev[k + n - 1])
            }
            return banned
        }
    }
}
