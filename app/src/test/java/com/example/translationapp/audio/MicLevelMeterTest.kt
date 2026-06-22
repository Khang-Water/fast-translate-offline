package com.example.translationapp.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MicLevelMeterTest {
    @Test
    fun silenceReturnsZero() {
        assertEquals(0f, MicLevelMeter.levelFromPcm(shortArrayOf(0, 0, 0)), 0.0001f)
    }

    @Test
    fun louderAudioReturnsHigherLevel() {
        val quiet = MicLevelMeter.levelFromPcm(shortArrayOf(400, -400, 400, -400))
        val loud = MicLevelMeter.levelFromPcm(shortArrayOf(4000, -4000, 4000, -4000))

        assertTrue(loud > quiet)
        assertTrue(quiet > 0f)
    }

    @Test
    fun clippedAudioIsCappedAtOne() {
        val level = MicLevelMeter.levelFromPcm(shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE))

        assertEquals(1f, level, 0.0001f)
    }
}
