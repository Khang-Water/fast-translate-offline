package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unit tests for SpokenNormVi's pure orchestration helpers (no ONNX/Context). */
class SpokenNormViLogicTest {

    @Test
    fun groupSpansSplitsOnEachB() {
        // 0=O 1=B 2=I : <s> O, then B I I, then a second phrase B I
        val tags = intArrayOf(0, 1, 2, 2, 1, 2, 0)
        assertEquals(listOf(1 to 4, 4 to 6), SpokenNormVi.groupSpans(tags))
    }

    @Test
    fun groupSpansHandlesTrailingBAndAllO() {
        assertEquals(listOf(3 to 4), SpokenNormVi.groupSpans(intArrayOf(0, 0, 0, 1)))
        assertEquals(emptyList<Pair<Int, Int>>(), SpokenNormVi.groupSpans(intArrayOf(0, 0, 2, 2)))
    }

    @Test
    fun bannedByNgramBlocksRepeatTrigram() {
        // after [...,1,2], emitting 3 would repeat the trigram [1,2,3]
        assertEquals(setOf(3L), SpokenNormVi.bannedByNgram(listOf(1L, 2L, 3L, 1L, 2L), 3))
    }

    @Test
    fun bannedByNgramEmptyWhenTooShortOrDisabled() {
        assertEquals(emptySet<Long>(), SpokenNormVi.bannedByNgram(listOf(5L), 3))
        assertEquals(emptySet<Long>(), SpokenNormVi.bannedByNgram(listOf(1L, 2L, 3L), 0))
    }
}
