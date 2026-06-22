package com.example.translationapp.feature_asr.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptStitcherTest {
    @Test
    fun removesRepeatedBoundaryText() {
        val result = TranscriptStitcher().stitch(
            committed = "hom nay chung toi kiem tra mong cong trinh",
            next = "mong cong trinh va phan cot tang mot",
        )

        assertEquals(
            "hom nay chung toi kiem tra mong cong trinh va phan cot tang mot",
            result,
        )
    }
}

