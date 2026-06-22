package com.example.translationapp.feature_asr.streaming

import com.example.translationapp.engine.Lang

class StreamingSegmentController(
    private val lang: Lang,
    private val onEvent: (StreamingAsrEvent) -> Unit,
    private val stableTextMs: Long = DEFAULT_STABLE_TEXT_MS,
    private val minFinalChars: Int = defaultMinFinalChars(lang),
    private val maxSegmentMs: Long = DEFAULT_MAX_SEGMENT_MS,
    // Semantic VAD. Pass a detector that matches [lang]. When detector is null, behavior is
    // unchanged (silence rules only).
    // GUARD-ONLY: the detector can only DELAY finalization (hold an incomplete-looking utterance),
    // never finalize earlier than the silence rules — so it cannot cause a premature cut / send a
    // fragment to MT. It judges semantic completeness on cased+punctuated text (the detector chains
    // a capu restorer internally, since VI ASR is ALL-CAPS/no-punct).
    private val turnDetector: SemanticTurnDetector? = null,
    private val semanticHoldThreshold: Float = DEFAULT_SEMANTIC_HOLD,
    private val extraHoldMs: Long = DEFAULT_EXTRA_HOLD_MS,
) {
    private var segmentIndex = 0
    private var segmentStartMs = 0L
    private var lastText = ""
    private var lastTextChangedMs = 0L
    private var hasPartial = false
    // Throttle: cache the last text we asked the detector about + its answer, so inference
    // runs ~once per finalize trigger instead of once per recognizer callback.
    private var lastProbedText = ""
    private var lastProbeProb = SemanticTurnDetector.NO_OPINION
    // When a finalize trigger fired but the detector said "incomplete", the timestamp we began holding.
    private var holdSinceMs = 0L

    fun onRecognizerText(text: String, nowMs: Long, endpoint: Boolean) {
        val normalized = text.trim()
        if (normalized.isEmpty()) return

        val changed = normalized != lastText
        if (changed) {
            // Segment duration counts from the FIRST text of the segment, not from the
            // previous finalize. Otherwise a long silence gap between segments eats the
            // maxSegmentMs budget and the next utterance is cut immediately (MaxSegment).
            if (!hasPartial) segmentStartMs = nowMs
            lastText = normalized
            lastTextChangedMs = nowMs
            hasPartial = true
            holdSinceMs = 0L // user resumed talking -> cancel any pending hold
            emitPartial(normalized)
        }

        val stable = !changed && nowMs - lastTextChangedMs >= stableTextMs
        val maxed = maxSegmentMs > 0 && nowMs - segmentStartMs >= maxSegmentMs
        val trigger = endpoint || stable

        // GUARD: a silence/stable trigger fired, but the detector thinks the utterance is not yet
        // complete -> hold and keep listening (avoid cutting mid-sentence). Bounded by extraHoldMs so
        // a detector miss only delays finalization, never blocks it forever.
        val incomplete = trigger && canFinalize(normalized) && isIncomplete(normalized)

        when {
            maxed && canFinalize(normalized) -> finalizeSegment(normalized, nowMs, FinalReason.MaxSegment)
            incomplete -> {
                if (holdSinceMs == 0L) holdSinceMs = nowMs
                if (nowMs - holdSinceMs >= extraHoldMs) {
                    finalizeSegment(normalized, nowMs, if (endpoint) FinalReason.Endpoint else FinalReason.StableText)
                }
                // else: keep holding (suppress finalize)
            }
            endpoint && canFinalize(normalized) -> finalizeSegment(normalized, nowMs, FinalReason.Endpoint)
            stable && canFinalize(normalized) -> finalizeSegment(normalized, nowMs, FinalReason.StableText)
        }
    }

    /** Throttled. True when the detector is confident the utterance is NOT yet complete. */
    private fun isIncomplete(text: String): Boolean {
        val detector = turnDetector ?: return false
        if (text != lastProbedText) {
            lastProbeProb = detector.pEnd(text)
            lastProbedText = text
        }
        val p = lastProbeProb
        return p != SemanticTurnDetector.NO_OPINION && p < semanticHoldThreshold
    }

    fun flush(nowMs: Long) {
        val text = lastText.trim()
        if (text.isNotEmpty()) {
            finalizeSegment(text, nowMs, FinalReason.Flush)
        }
    }

    fun discardPartial(nowMs: Long) {
        lastText = ""
        lastTextChangedMs = nowMs
        hasPartial = false
        lastProbedText = ""
        lastProbeProb = SemanticTurnDetector.NO_OPINION
        holdSinceMs = 0L
    }

    private fun emitPartial(text: String) {
        onEvent(
            StreamingAsrEvent(
                segmentIndex = segmentIndex,
                lang = lang,
                text = text,
                isFinal = false,
            ),
        )
    }

    private fun finalizeSegment(text: String, nowMs: Long, reason: FinalReason) {
        val mtSignal = MtInputSignal(
            segmentIndex = segmentIndex,
            lang = lang,
            text = text,
            startMs = segmentStartMs,
            endMs = nowMs,
        )
        // computeMs is filled later by StreamingAsrSession (only it knows decode wall-time).
        val metrics = AsrSegmentMetrics(
            audioMs = (nowMs - segmentStartMs).coerceAtLeast(0L),
            finalizeLatencyMs = (nowMs - lastTextChangedMs).coerceAtLeast(0L),
        )
        onEvent(
            StreamingAsrEvent(
                segmentIndex = segmentIndex,
                lang = lang,
                text = text,
                isFinal = true,
                reason = reason,
                mtSignal = mtSignal,
                metrics = metrics,
            ),
        )
        segmentIndex++
        segmentStartMs = nowMs
        lastText = ""
        lastTextChangedMs = nowMs
        hasPartial = false
        lastProbedText = ""
        lastProbeProb = SemanticTurnDetector.NO_OPINION
        holdSinceMs = 0L
    }

    private fun canFinalize(text: String): Boolean =
        hasPartial && text.length >= minFinalChars

    companion object {
        const val DEFAULT_STABLE_TEXT_MS = 750L
        const val DEFAULT_MIN_FINAL_CHARS = 8
        // ZH counts hanzi, not letters: 8 hanzi blocks short complete utterances
        // (e.g. 好的 / 没问题) from ever finalizing on endpoint.
        const val DEFAULT_MIN_FINAL_CHARS_ZH = 4

        fun defaultMinFinalChars(lang: Lang): Int =
            if (lang == Lang.ZH) DEFAULT_MIN_FINAL_CHARS_ZH else DEFAULT_MIN_FINAL_CHARS
        const val DEFAULT_MAX_SEGMENT_MS = 6_000L
        // Detector output is bimodal (~0.0 / ~1.0), so 0.5 sits safely in the dead zone.
        const val DEFAULT_SEMANTIC_HOLD = 0.5f
        // Max extra trailing silence to wait while holding an "incomplete" utterance before
        // finalizing anyway (bounds the latency cost of a detector miss). Set high enough
        // that the semantic detector can actually hold a mid-sentence thinking pause
        // (~1.5s) instead of cutting at the 0.5s silence rule and emitting a fragment.
        const val DEFAULT_EXTRA_HOLD_MS = 800L
    }
}
