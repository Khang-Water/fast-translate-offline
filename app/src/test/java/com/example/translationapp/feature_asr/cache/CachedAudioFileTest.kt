package com.example.translationapp.feature_asr.cache

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedAudioFileTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun readsAllPcmFromCache() {
        val cache = CachedAudioFile(tmp.newFile("audio.pcm"))

        cache.append(shortArrayOf(1, 2, 3))
        cache.append(shortArrayOf(4, 5))

        assertArrayEquals(shortArrayOf(1, 2, 3, 4, 5), cache.readAll())
        assertEquals(5, cache.sampleCount)
    }
}
