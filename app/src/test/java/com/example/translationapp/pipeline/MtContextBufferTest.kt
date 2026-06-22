package com.example.translationapp.pipeline

import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.streaming.FinalReason
import com.example.translationapp.feature_asr.streaming.MtInputSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MtContextBufferTest {
    @Test
    fun holdsEnglishSegmentThatEndsWithConnectorWord() {
        val buffer = MtContextBuffer()

        val output = buffer.accept(
            signal = signal(index = 0, text = "the cost of", endMs = 900),
            reason = FinalReason.Endpoint,
        )

        assertNull(output)
    }

    @Test
    fun joinsHeldEnglishSegmentWithNextSegmentBeforeSendingToMt() {
        val buffer = MtContextBuffer()

        buffer.accept(signal(index = 0, text = "the cost of", endMs = 900), FinalReason.Endpoint)
        val output = buffer.accept(
            signal = signal(index = 1, text = "the house is lower", startMs = 900, endMs = 2_000),
            reason = FinalReason.Endpoint,
        )

        requireNotNull(output)
        assertEquals("the cost of the house is lower", output.text)
        assertEquals(listOf(0, 1), output.sourceSegmentIndexes)
        assertEquals(MtContextFlushReason.ReadyContext, output.reason)
    }

    @Test
    fun flushesHeldTextWhenRecordingStops() {
        val buffer = MtContextBuffer()

        buffer.accept(signal(index = 0, text = "the cost of", endMs = 900), FinalReason.Endpoint)
        val output = buffer.flush(nowMs = 1_100)

        requireNotNull(output)
        assertEquals("the cost of", output.text)
        assertEquals(MtContextFlushReason.UserStop, output.reason)
    }

    @Test
    fun sendsVeryLongContextToAvoidStallingMt() {
        val buffer = MtContextBuffer(maxContextMs = 8_000)

        val output = buffer.accept(
            signal = signal(
                index = 0,
                text = "this phrase keeps going without a clean sentence boundary",
                endMs = 8_100,
            ),
            reason = FinalReason.StableText,
        )

        requireNotNull(output)
        assertEquals(MtContextFlushReason.MaxDuration, output.reason)
    }

    @Test
    fun holdsEnglishSegmentThatEndsWithAuxiliaryVerb() {
        val buffer = MtContextBuffer()

        val output = buffer.accept(
            signal = signal(index = 0, text = "you think but there is", endMs = 1_000),
            reason = FinalReason.Endpoint,
        )

        assertNull(output)
    }

    @Test
    fun holdsVietnameseSegmentThatEndsWithConnectorWord() {
        val buffer = MtContextBuffer()

        val output = buffer.accept(
            signal = MtInputSignal(
                segmentIndex = 0,
                lang = Lang.VI,
                text = "toi dang kiem tra va",
                startMs = 0,
                endMs = 1_000,
            ),
            reason = FinalReason.Endpoint,
        )

        assertNull(output)
    }

    private fun signal(
        index: Int,
        text: String,
        startMs: Long = 0,
        endMs: Long,
    ) = MtInputSignal(
        segmentIndex = index,
        lang = Lang.EN,
        text = text,
        startMs = startMs,
        endMs = endMs,
    )
}
