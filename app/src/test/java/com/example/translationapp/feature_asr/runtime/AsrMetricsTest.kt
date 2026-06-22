package com.example.translationapp.feature_asr.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrMetricsTest {
    @Test
    fun calculatesRtf() {
        val metrics = AsrMetrics(language = "VI", audioMs = 2_000, inferenceMs = 500)

        assertEquals(0.25, metrics.rtf, 0.0001)
        assertTrue(metrics.toLogLine().contains("rtf=0.25"))
    }
}

