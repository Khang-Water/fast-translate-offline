package com.example.translationapp.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BertWordPieceTokenizerTest {

    // ids: 0=[PAD] 1=[UNK] 2=[CLS] 3=[SEP], rest are content tokens by index.
    private val specials = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]")

    private fun tok(vararg content: String) =
        BertWordPieceTokenizer.fromVocab(specials + content.toList())

    @Test
    fun wrapsWithClsAndSepAndKeepsVietnameseDiacritics() {
        // "chào" carries a diacritic; cased tokenizer must match it as-is (no lowercase/strip).
        val t = tok("xin", "chào")
        val enc = t.encode("xin chào")
        assertArrayEquals(longArrayOf(2, 4, 5, 3), enc.inputIds)
        assertArrayEquals(longArrayOf(1, 1, 1, 1), enc.attentionMask)
    }

    @Test
    fun splitsSubwordsWithContinuationPrefix() {
        val t = tok("play", "##ing")
        val enc = t.encode("playing")
        assertArrayEquals(longArrayOf(2, 4, 5, 3), enc.inputIds) // [CLS] play ##ing [SEP]
    }

    @Test
    fun fallsBackToUnkWhenUnmatchable() {
        val t = tok() // only special tokens -> nothing matches
        val enc = t.encode("hello")
        assertArrayEquals(longArrayOf(2, 1, 3), enc.inputIds) // [CLS] [UNK] [SEP]
    }

    @Test
    fun splitsPunctuationIntoOwnTokens() {
        val t = tok("hi", ",")
        val enc = t.encode("hi,")
        assertArrayEquals(longArrayOf(2, 4, 5, 3), enc.inputIds) // [CLS] hi , [SEP]
    }

    @Test
    fun truncatesBodyToFitMaxLen() {
        val t = tok("a", "b", "c", "d")
        val enc = t.encode("a b c d", maxLen = 4) // [CLS] + 2 body + [SEP]
        assertEquals(4, enc.inputIds.size)
        assertArrayEquals(longArrayOf(2, 4, 5, 3), enc.inputIds) // [CLS] a b [SEP]
    }
}
