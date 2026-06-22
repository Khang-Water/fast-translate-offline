package com.example.translationapp.feature_asr.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorRateTest {
    @Test
    fun calculatesWordErrorRate() {
        assertEquals(
            0.25,
            ErrorRate.wordErrorRate("one two three four", "one two four"),
            0.0001,
        )
    }

    @Test
    fun calculatesCharErrorRate() {
        assertEquals(
            0.25,
            ErrorRate.charErrorRate("abcd", "acd"),
            0.0001,
        )
    }

    @Test
    fun calculatesCjkCharacterWordErrorRateIgnoringSpaces() {
        assertEquals(
            0.0,
            ErrorRate.cjkCharacterWordErrorRate(
                reference = "\u5bf9 \u6211 \u505a \u4e86 \u4ecb \u7ecd",
                hypothesis = "\u5bf9\u6211\u505a\u4e86\u4ecb\u7ecd",
            ),
            0.0001,
        )
    }
}

