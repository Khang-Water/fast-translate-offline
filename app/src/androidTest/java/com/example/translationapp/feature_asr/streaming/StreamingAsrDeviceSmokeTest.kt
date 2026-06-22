package com.example.translationapp.feature_asr.streaming

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.translationapp.audio.WavReader
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.AsrRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamingAsrDeviceSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val registry = AsrRegistry(context)
    private val wavReader = WavReader()

    @After
    fun tearDown() {
        registry.release()
    }

    @Test
    fun vietnameseStreamingAssetWavProducesTranscript() {
        assertStreamingAssetTranscribes(
            assetPath = "models/asr_streaming/vi/test_wavs/0.wav",
            lang = Lang.VI,
        )
    }

    @Test
    fun englishStreamingAssetWavProducesTranscript() {
        assertStreamingAssetTranscribes(
            assetPath = "models/asr_streaming/en/test_wavs/0.wav",
            lang = Lang.EN,
        )
    }

    @Test
    fun chineseStreamingAssetWavProducesTranscript() {
        assertStreamingAssetTranscribes(
            assetPath = "models/asr_streaming/zh/test_wavs/DEV_T0000000000.wav",
            lang = Lang.ZH,
        )
    }

    @Test
    fun repeatedStreamingRunsStartFromFreshStreamState() {
        val first = streamAssetOnce(
            assetPath = "models/asr_streaming/en/test_wavs/0.wav",
            lang = Lang.EN,
            logName = "repeat_first.log",
        )
        val second = streamAssetOnce(
            assetPath = "models/asr_streaming/en/test_wavs/0.wav",
            lang = Lang.EN,
            logName = "repeat_second.log",
        )

        assertTrue("Expected first run transcript", first.result.text.isNotBlank())
        assertTrue("Expected second run transcript", second.result.text.isNotBlank())
        assertEquals(first.result.text, second.result.text)
        assertEquals(first.events.first().text, second.events.first().text)
    }

    private fun assertStreamingAssetTranscribes(assetPath: String, lang: Lang) {
        val output = streamAssetOnce(
            assetPath = assetPath,
            lang = lang,
            logName = "streaming_${lang.name}.log",
        )

        assertEquals(lang, output.result.lang)
        assertTrue("Expected non-empty streaming ASR text for $assetPath", output.result.text.isNotBlank())
        assertTrue("Expected positive streaming latency for $assetPath", output.result.latencyMs >= 0)
        assertTrue("Expected at least one streaming event for $assetPath", output.events.isNotEmpty())
        assertTrue("Expected emulator streaming smoke to finish", output.elapsedMs > 0)
    }

    private fun streamAssetOnce(
        assetPath: String,
        lang: Lang,
        logName: String,
    ): StreamingRunOutput {
        val wav = context.assets.open(assetPath).use { wavReader.read(it) }
        val cacheDir = File(context.cacheDir, "streaming-device-smoke").also { it.mkdirs() }
        val events = mutableListOf<StreamingAsrEvent>()
        val session = StreamingAsrSession(
            lang = lang,
            registry = registry,
            transcriptCache = StreamingTranscriptCache(cacheDir, logName),
            onEvent = { events.add(it) },
        )

        val startedAt = System.nanoTime()
        try {
            session.prepare()
            feedChunks(session, wav.pcm, wav.sampleRate)
            val result = session.finish()
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

            return StreamingRunOutput(result, events.toList(), elapsedMs)
        } finally {
            session.release()
        }
    }

    private fun feedChunks(session: StreamingAsrSession, pcm: ShortArray, sampleRate: Int) {
        val chunkSamples = (sampleRate / 10).coerceAtLeast(1)
        var offset = 0
        while (offset < pcm.size) {
            val end = minOf(offset + chunkSamples, pcm.size)
            session.acceptPcm(pcm.copyOfRange(offset, end), sampleRate)
            offset = end
        }
    }

    private data class StreamingRunOutput(
        val result: com.example.translationapp.engine.AsrResult,
        val events: List<StreamingAsrEvent>,
        val elapsedMs: Long,
    )
}
