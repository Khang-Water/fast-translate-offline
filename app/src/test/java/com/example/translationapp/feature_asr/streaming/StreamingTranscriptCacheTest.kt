package com.example.translationapp.feature_asr.streaming

import com.example.translationapp.engine.Lang
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingTranscriptCacheTest {
    @Test
    fun appendsPartialFinalAndMtSignalLines() {
        val dir = createTempDir(prefix = "streaming-transcript-cache")
        val cache = StreamingTranscriptCache(dir)

        cache.append(
            StreamingAsrEvent(
                segmentIndex = 0,
                lang = Lang.VI,
                text = "hom nay toi",
                isFinal = false,
            ),
        )
        cache.append(
            StreamingAsrEvent(
                segmentIndex = 0,
                lang = Lang.VI,
                text = "hom nay toi kiem tra",
                isFinal = true,
                reason = FinalReason.Endpoint,
                mtSignal = MtInputSignal(
                    segmentIndex = 0,
                    lang = Lang.VI,
                    text = "hom nay toi kiem tra",
                    startMs = 0,
                    endMs = 900,
                ),
            ),
        )

        val lines = cache.file.readLines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].contains("ASR partial segment=0 lang=VI text=hom nay toi"))
        assertTrue(lines[1].contains("ASR final segment=0 lang=VI reason=Endpoint text=hom nay toi kiem tra"))
        assertTrue(lines[2].contains("MT signal segment=0 lang=VI startMs=0 endMs=900 text=hom nay toi kiem tra"))
    }

    private fun createTempDir(prefix: String): File {
        val dir = kotlin.io.path.createTempDirectory(prefix).toFile()
        dir.deleteOnExit()
        return dir
    }
}
