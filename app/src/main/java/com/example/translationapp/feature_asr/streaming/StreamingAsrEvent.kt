package com.example.translationapp.feature_asr.streaming

import com.example.translationapp.engine.Lang

data class MtInputSignal(
    val segmentIndex: Int,
    val lang: Lang,
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Per-segment ASR timing, attached to final events only.
 * - [audioMs]: spoken duration of the segment (endMs - startMs on the audio clock).
 * - [computeMs]: wall-clock decode time spent producing this segment.
 * - [finalizeLatencyMs]: trailing wait from the last recognized word to finalization
 *   (silence/stability rule + any semantic-VAD hold).
 */
data class AsrSegmentMetrics(
    val audioMs: Long = 0L,
    val computeMs: Long = 0L,
    val finalizeLatencyMs: Long = 0L,
) {
    val rtf: Double get() = if (audioMs > 0) computeMs.toDouble() / audioMs else 0.0
}

data class StreamingAsrEvent(
    val segmentIndex: Int,
    val lang: Lang,
    val text: String,
    val isFinal: Boolean,
    val reason: FinalReason? = null,
    val mtSignal: MtInputSignal? = null,
    val metrics: AsrSegmentMetrics? = null,
)

enum class FinalReason {
    Endpoint,
    StableText,
    MaxSegment,
    Flush,
}
