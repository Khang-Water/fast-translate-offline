package com.example.translationapp.engine

import android.content.Context
import java.text.Normalizer

/**
 * BERT WordPiece tokenizer for DistilBERT multilingual-cased (Namo Turn Detector).
 *
 * NOTE: this is intentionally separate from [OnnxTranslator]'s SimpleTokenizer, which is
 * SentencePiece-style ('▁' + vocab.json) and incompatible with BERT WordPiece.
 *
 * Faithful port of HuggingFace BertTokenizer with do_lower_case=False, strip_accents=False
 * (cased — Vietnamese diacritics MUST survive), handle_chinese_chars=True.
 *
 * Encodes `[CLS] tokens... [SEP]` and returns matching ids + attention mask.
 */
class BertWordPieceTokenizer private constructor(
    private val vocab: Map<String, Int>,
) {
    private val unkId = vocab[UNK_TOKEN] ?: error("vocab missing $UNK_TOKEN")
    private val clsId = vocab[CLS_TOKEN] ?: error("vocab missing $CLS_TOKEN")
    private val sepId = vocab[SEP_TOKEN] ?: error("vocab missing $SEP_TOKEN")

    data class Encoded(val inputIds: LongArray, val attentionMask: LongArray)

    /**
     * Tokenize [text] into `[CLS] ... [SEP]` ids. The body is truncated so the total length
     * (including the two special tokens) never exceeds [maxLen].
     */
    fun encode(text: String, maxLen: Int = DEFAULT_MAX_LEN): Encoded {
        val bodyBudget = (maxLen - 2).coerceAtLeast(0)
        val pieceIds = ArrayList<Long>(maxLen)
        pieceIds.add(clsId.toLong())
        for (word in basicTokenize(text)) {
            if (pieceIds.size - 1 >= bodyBudget) break
            for (sub in wordPiece(word)) {
                if (pieceIds.size - 1 >= bodyBudget) break
                pieceIds.add(sub.toLong())
            }
        }
        pieceIds.add(sepId.toLong())
        val ids = pieceIds.toLongArray()
        val mask = LongArray(ids.size) { 1L }
        return Encoded(ids, mask)
    }

    // ---- BasicTokenizer (clean -> CJK split -> whitespace split -> punctuation split) ----

    private fun basicTokenize(text: String): List<String> {
        val cleaned = cleanAndPadCjk(Normalizer.normalize(text, Normalizer.Form.NFC))
        val out = ArrayList<String>()
        for (token in cleaned.split(WHITESPACE).filter { it.isNotEmpty() }) {
            // do_lower_case=False, strip_accents=False -> leave token as-is, only split punctuation.
            out.addAll(splitOnPunctuation(token))
        }
        return out
    }

    private fun cleanAndPadCjk(text: String): String {
        val sb = StringBuilder(text.length + 16)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == 0 || cp == 0xFFFD || isControl(cp) -> { /* drop */ }
                isWhitespace(cp) -> sb.append(' ')
                isChineseChar(cp) -> { sb.append(' '); sb.appendCodePoint(cp); sb.append(' ') }
                else -> sb.appendCodePoint(cp)
            }
        }
        return sb.toString()
    }

    private fun splitOnPunctuation(token: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < token.length) {
            val cp = token.codePointAt(i)
            i += Character.charCount(cp)
            if (isPunctuation(cp)) {
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.setLength(0) }
                out.add(String(Character.toChars(cp)))
            } else {
                cur.appendCodePoint(cp)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    // ---- WordPiece (greedy longest-match with '##' continuation) ----

    private fun wordPiece(word: String): List<Int> {
        if (word.length > MAX_CHARS_PER_WORD) return listOf(unkId)
        val ids = ArrayList<Int>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var curId: Int? = null
            while (start < end) {
                val piece = if (start > 0) "##" + word.substring(start, end) else word.substring(start, end)
                val id = vocab[piece]
                if (id != null) { curId = id; break }
                end--
            }
            if (curId == null) return listOf(unkId) // unmatchable char -> whole word is [UNK]
            ids.add(curId)
            start = end
        }
        return ids
    }

    // ---- Unicode class helpers (match HF BertTokenizer definitions) ----

    private fun isWhitespace(cp: Int): Boolean =
        cp == ' '.code || cp == '\t'.code || cp == '\n'.code || cp == '\r'.code ||
            Character.getType(cp) == Character.SPACE_SEPARATOR.toInt()

    private fun isControl(cp: Int): Boolean {
        if (cp == '\t'.code || cp == '\n'.code || cp == '\r'.code) return false
        return when (Character.getType(cp)) {
            Character.CONTROL.toInt(), Character.FORMAT.toInt(),
            Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt(),
            Character.PRIVATE_USE.toInt(), Character.SURROGATE.toInt() -> true
            else -> false
        }
    }

    private fun isPunctuation(cp: Int): Boolean {
        // ASCII non-alphanumeric ranges are punctuation, plus any Unicode punctuation category.
        if (cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126) return true
        return when (Character.getType(cp)) {
            Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }

    private fun isChineseChar(cp: Int): Boolean =
        (cp in 0x4E00..0x9FFF) || (cp in 0x3400..0x4DBF) || (cp in 0x20000..0x2A6DF) ||
            (cp in 0x2A700..0x2B73F) || (cp in 0x2B740..0x2B81F) || (cp in 0x2B820..0x2CEAF) ||
            (cp in 0xF900..0xFAFF) || (cp in 0x2F800..0x2FA1F)

    companion object {
        const val DEFAULT_MAX_LEN = 64
        private const val MAX_CHARS_PER_WORD = 100
        private const val UNK_TOKEN = "[UNK]"
        private const val CLS_TOKEN = "[CLS]"
        private const val SEP_TOKEN = "[SEP]"
        private val WHITESPACE = Regex("\\s+")

        /** Load `vocab.txt` (one token per line; line index = id) from an assets dir. */
        fun fromAssets(context: Context, dir: String, fileName: String = "vocab.txt"): BertWordPieceTokenizer {
            val vocab = HashMap<String, Int>()
            context.assets.open("$dir/$fileName").bufferedReader().useLines { lines ->
                lines.forEachIndexed { idx, line -> vocab[line.trim()] = idx }
            }
            return BertWordPieceTokenizer(vocab)
        }

        /** Build directly from a token list (testing). */
        fun fromVocab(tokens: List<String>): BertWordPieceTokenizer =
            BertWordPieceTokenizer(tokens.withIndex().associate { (i, t) -> t to i })
    }
}
