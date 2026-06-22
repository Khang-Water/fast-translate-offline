package com.example.translationapp.feature_asr.streaming

import com.example.translationapp.engine.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingSegmentControllerTest {
    @Test
    fun emitsPartialTextWithoutMtSignal() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 1_000,
        )

        controller.onRecognizerText(text = "hom nay toi", nowMs = 100, endpoint = false)

        assertEquals(1, events.size)
        val event = events.single()
        assertFalse(event.isFinal)
        assertEquals("hom nay toi", event.text)
        assertEquals(null, event.mtSignal)
    }

    @Test
    fun finalizesWhenEndpointArrivesAndCreatesMtSignal() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 1_000,
        )

        controller.onRecognizerText(text = "hom nay toi kiem tra may", nowMs = 100, endpoint = false)
        controller.onRecognizerText(text = "hom nay toi kiem tra may", nowMs = 500, endpoint = true)

        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals("hom nay toi kiem tra may", final.text)
        assertEquals("hom nay toi kiem tra may", final.mtSignal?.text)
        assertEquals(0, final.mtSignal?.segmentIndex)
    }

    @Test
    fun finalizesWhenTextRemainsStableLongEnough() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.EN,
            onEvent = { events.add(it) },
            stableTextMs = 1_000,
        )

        controller.onRecognizerText(text = "check the offline mode", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "check the offline mode", nowMs = 1_100, endpoint = false)

        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(Lang.EN, final.mtSignal?.lang)
        assertEquals("check the offline mode", final.mtSignal?.text)
    }

    @Test
    fun doesNotFinalizeVeryShortTextUntilFlush() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            minFinalChars = 5,
        )

        controller.onRecognizerText(text = "ok", nowMs = 0, endpoint = true)
        assertFalse(events.any { it.isFinal })

        controller.flush(nowMs = 200)
        assertTrue(events.last().isFinal)
        assertEquals("ok", events.last().mtSignal?.text)
    }

    @Test
    fun finalizesWhenSegmentDurationReachesCap() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.EN,
            onEvent = { events.add(it) },
            stableTextMs = 10_000,
            minFinalChars = 8,
            maxSegmentMs = 6_000,
        )

        controller.onRecognizerText(text = "this phrase should close early", nowMs = 1_000, endpoint = false)
        // Cap counts from the FIRST text of the segment (1s), not from t=0.
        controller.onRecognizerText(text = "this phrase should close early enough", nowMs = 7_000, endpoint = false)

        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.MaxSegment, final.reason)
        assertEquals("this phrase should close early enough", final.mtSignal?.text)
    }

    @Test
    fun silenceGapBetweenSegmentsDoesNotEatMaxSegmentBudget() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.EN,
            onEvent = { events.add(it) },
            stableTextMs = 700,
            minFinalChars = 8,
            maxSegmentMs = 6_000,
        )

        // Segment 0 finalizes via endpoint at t=2s.
        controller.onRecognizerText(text = "first segment text", nowMs = 1_000, endpoint = false)
        controller.onRecognizerText(text = "first segment text", nowMs = 2_000, endpoint = true)
        assertEquals(FinalReason.Endpoint, events.last().reason)

        // Long silence, then new speech at t=10s. Must NOT be cut as MaxSegment
        // (10s - 2s > 6s only because of the silence gap).
        controller.onRecognizerText(text = "second segment new words", nowMs = 10_000, endpoint = false)
        assertTrue(events.last().let { !it.isFinal })

        // Finalizes by stable text, with startMs at the segment's first speech.
        controller.onRecognizerText(text = "second segment new words", nowMs = 10_800, endpoint = false)
        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.StableText, final.reason)
        assertEquals(10_000L, final.mtSignal?.startMs)
    }

    @Test
    fun chineseDefaultMinFinalCharsAllowsShortUtterances() {
        assertEquals(4, StreamingSegmentController.defaultMinFinalChars(Lang.ZH))
        assertEquals(8, StreamingSegmentController.defaultMinFinalChars(Lang.VI))

        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.ZH,
            onEvent = { events.add(it) },
            stableTextMs = 700,
        )
        controller.onRecognizerText(text = "没问题啊", nowMs = 1_000, endpoint = true)
        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals("没问题啊", final.text)
    }

    // ---- Semantic VAD (guard-only: the detector can only DELAY finalization, never speed it up) ----

    private class FakeTurnDetector(var prob: Float) : SemanticTurnDetector {
        var calls = 0
        override fun pEnd(text: String): Float { calls++; return prob }
    }

    @Test
    fun guardHoldsIncompleteUtteranceThenFinalizesAfterExtraHold() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            maxSegmentMs = 30_000,
            turnDetector = FakeTurnDetector(0.05f), // "incomplete"
            extraHoldMs = 1_000,
        )

        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 0, endpoint = false)
        // Stable timer satisfied at 600ms, but detector says incomplete -> hold begins, no finalize.
        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 600, endpoint = false)
        assertFalse(events.any { it.isFinal })
        // Still within the extra-hold window (600 + 1000 = 1600) -> still held.
        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 1_400, endpoint = false)
        assertFalse(events.any { it.isFinal })
        // Past the extra-hold deadline -> finalize anyway (bounded), with the original trigger reason.
        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 1_700, endpoint = false)
        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.StableText, final.reason)
    }

    @Test
    fun guardDoesNotHoldWhenDetectorSaysComplete() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            turnDetector = FakeTurnDetector(0.95f), // "complete" -> no hold
        )

        controller.onRecognizerText(text = "tôi tên là nam", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "tôi tên là nam", nowMs = 600, endpoint = false)

        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.StableText, final.reason) // finalized normally at the stable timer
        assertEquals(600L, final.mtSignal?.endMs)
    }

    @Test
    fun guardHoldResetsWhenUserResumesTalking() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            maxSegmentMs = 30_000,
            turnDetector = FakeTurnDetector(0.05f),
            extraHoldMs = 1_000,
        )

        controller.onRecognizerText(text = "tôi muốn", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "tôi muốn", nowMs = 600, endpoint = false) // hold starts at 600
        // User resumes before the hold deadline -> hold must reset.
        controller.onRecognizerText(text = "tôi muốn đặt một phòng", nowMs = 700, endpoint = false)
        // If the hold had NOT reset it would fire at 600+1000=1600; assert it does not.
        controller.onRecognizerText(text = "tôi muốn đặt một phòng", nowMs = 1_600, endpoint = false)
        assertFalse(events.any { it.isFinal })
    }

    @Test
    fun maxSegmentCapBeatsGuardHold() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            maxSegmentMs = 2_000,
            turnDetector = FakeTurnDetector(0.05f),
            extraHoldMs = 60_000, // would hold "forever" if the cap didn't win
        )

        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 600, endpoint = false)
        assertFalse(events.any { it.isFinal })
        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 2_000, endpoint = false)
        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.MaxSegment, final.reason)
    }

    @Test
    fun detectorIsNeverConsultedWhenAbsentForNonVietnamese() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.EN,
            onEvent = { events.add(it) },
            stableTextMs = 500,
        )

        controller.onRecognizerText(text = "this is english text", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "this is english text", nowMs = 600, endpoint = false)

        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.StableText, final.reason)
    }

    @Test
    fun guardCanHoldChineseUtteranceWhenDetectorIsProvided() {
        val events = mutableListOf<StreamingAsrEvent>()
        val detector = FakeTurnDetector(0.05f)
        val controller = StreamingSegmentController(
            lang = Lang.ZH,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            minFinalChars = 1,
            maxSegmentMs = 30_000,
            turnDetector = detector,
            extraHoldMs = 1_000,
        )

        controller.onRecognizerText(text = "\u6211\u4eca\u5929\u60f3\u8bf4\u56e0\u4e3a", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "\u6211\u4eca\u5929\u60f3\u8bf4\u56e0\u4e3a", nowMs = 600, endpoint = false)

        assertFalse(events.any { it.isFinal })
        assertEquals(1, detector.calls)
    }

    @Test
    fun chineseHeuristicDetectorOnlyGuardsObviousOpenEndings() {
        val detector = ChineseHeuristicTurnDetector()

        assertTrue(detector.pEnd("\u6211\u4eca\u5929\u60f3\u8bf4\u56e0\u4e3a") < 0.5f)
        assertEquals(SemanticTurnDetector.NO_OPINION, detector.pEnd("\u6211\u4eca\u5929\u53bb\u5317\u4eac"))
        assertTrue(detector.pEnd("\u4f60\u597d\u5417") > 0.5f)
    }

    @Test
    fun noOpinionFallsBackToExistingRules() {
        val events = mutableListOf<StreamingAsrEvent>()
        val controller = StreamingSegmentController(
            lang = Lang.VI,
            onEvent = { events.add(it) },
            stableTextMs = 500,
            turnDetector = FakeTurnDetector(SemanticTurnDetector.NO_OPINION),
        )

        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 0, endpoint = false)
        controller.onRecognizerText(text = "tôi muốn nói rằng", nowMs = 600, endpoint = false)

        val final = events.last()
        assertTrue(final.isFinal)
        assertEquals(FinalReason.StableText, final.reason)
    }
}
