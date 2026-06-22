package com.example.translationapp.feature_asr.streaming

import com.example.translationapp.engine.Lang
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingAsrSessionTest {
    @Test
    fun prepareResetsRecognizerBeforeAcceptingNewAudio() {
        val recognizer = FakeStreamingRecognizer(leftoverText = "kia")
        val events = mutableListOf<StreamingAsrEvent>()
        val session = StreamingAsrSession(
            lang = Lang.VI,
            registry = null,
            transcriptCache = StreamingTranscriptCache(tempDir(), "prepare_reset.log"),
            onEvent = { events.add(it) },
            recognizerFactory = { recognizer },
            eventLogger = {},
        )

        session.prepare()
        session.acceptPcm(shortArrayOf(1, 2, 3), 16_000)

        assertEquals(1, recognizer.resetCount)
        assertTrue(events.none { it.text == "kia" })
        assertEquals("new text", events.single().text)
    }

    @Test
    fun finishResetsRecognizerForNextSession() {
        val recognizer = FakeStreamingRecognizer(leftoverText = "")
        val session = StreamingAsrSession(
            lang = Lang.EN,
            registry = null,
            transcriptCache = StreamingTranscriptCache(tempDir(), "finish_reset.log"),
            onEvent = {},
            recognizerFactory = { recognizer },
            eventLogger = {},
        )

        session.prepare()
        session.acceptPcm(shortArrayOf(1, 2, 3), 16_000)
        session.finish()

        assertTrue(recognizer.resetCount >= 2)
    }

    @Test
    fun discardResetsRecognizerAndEmitsNoFinalEvent() {
        val recognizer = FakeStreamingRecognizer(leftoverText = "")
        val events = mutableListOf<StreamingAsrEvent>()
        val session = StreamingAsrSession(
            lang = Lang.EN,
            registry = null,
            transcriptCache = StreamingTranscriptCache(tempDir(), "discard_reset.log"),
            onEvent = { events.add(it) },
            recognizerFactory = { recognizer },
            eventLogger = {},
        )

        session.prepare()
        session.acceptPcm(shortArrayOf(1, 2, 3), 16_000)
        session.discard()

        assertTrue(recognizer.resetCount >= 2)
        assertTrue(events.any { !it.isFinal && it.text == "new text" })
        assertTrue(events.none { it.isFinal })
    }

    @Test
    fun finishFeedsTrailingSilenceBeforeInputFinished() {
        val recognizer = SilenceSensitiveRecognizer()
        val events = mutableListOf<StreamingAsrEvent>()
        val session = StreamingAsrSession(
            lang = Lang.EN,
            registry = null,
            transcriptCache = StreamingTranscriptCache(tempDir(), "finish_silence.log"),
            onEvent = { events.add(it) },
            recognizerFactory = { recognizer },
            eventLogger = {},
        )

        session.prepare()
        session.acceptPcm(ShortArray(160) { 1 }, 16_000)
        val result = session.finish()

        assertEquals("final text after silence", result.text)
        assertTrue("Expected final trailing silence", recognizer.lastTrailingSilenceSamples >= 8_000)
        assertTrue(events.any { it.isFinal && it.reason == FinalReason.Endpoint })
    }

    private fun tempDir(): File =
        createTempFile(prefix = "streaming-session", suffix = ".tmp")
            .also { it.delete() }
            .also { it.mkdirs() }

    private class FakeStreamingRecognizer(
        private var leftoverText: String,
    ) : StreamingAsrRecognizer {
        var resetCount = 0

        override fun acceptPcm(pcm: ShortArray, sampleRate: Int): StreamingRecognitionResult? =
            StreamingRecognitionResult(
                text = leftoverText.ifBlank { "new text" },
                endpoint = false,
            )

        override fun inputFinished(): StreamingRecognitionResult? =
            StreamingRecognitionResult(text = "new text", endpoint = true)

        override fun reset() {
            resetCount++
            leftoverText = ""
        }

        override fun release() = Unit
    }

    private class SilenceSensitiveRecognizer : StreamingAsrRecognizer {
        var trailingSilenceSamples = 0
        var lastTrailingSilenceSamples = 0
        private var hasSpeech = false
        private var emitted = false

        override fun acceptPcm(pcm: ShortArray, sampleRate: Int): StreamingRecognitionResult? {
            if (pcm.any { it != 0.toShort() }) {
                hasSpeech = true
                trailingSilenceSamples = 0
                return null
            }
            if (hasSpeech) {
                trailingSilenceSamples += pcm.size
            }
                if (!emitted && trailingSilenceSamples >= sampleRate * 500 / 1000) {
                emitted = true
                lastTrailingSilenceSamples = trailingSilenceSamples
                return StreamingRecognitionResult(text = "final text after silence", endpoint = true)
            }
            return null
        }

        override fun inputFinished(): StreamingRecognitionResult? = null

        override fun reset() {
            hasSpeech = false
            trailingSilenceSamples = 0
        }

        override fun release() = Unit
    }
}
