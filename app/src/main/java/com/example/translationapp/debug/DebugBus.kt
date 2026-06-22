package com.example.translationapp.debug

import android.os.SystemClock
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.streaming.FinalReason
import com.example.translationapp.pipeline.TurnResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory debug event collector. Pipeline producers (MainActivity) publish completed turns and
 * raw ASR segment events here; [com.example.translationapp.ui.DebugActivity] observes the flows.
 *
 * Process-scoped singleton: data lives only while the app process is alive and is intentionally
 * NOT persisted. Lists are size-capped so a long session can't grow memory without bound.
 */
object DebugBus {
    private const val MAX_TURNS = 200
    private const val MAX_EVENTS = 500

    /** One completed ASR->MT->TTS turn with per-stage latencies. */
    data class TurnEntry(
        val index: Int,
        val tElapsedMs: Long,
        val rawSrcText: String,
        val srcText: String,
        val tgtText: String,
        val ttsInputText: String,
        val src: Lang,
        val tgt: Lang,
        val asrMs: Long,
        val mtMs: Long,
        val ttsMs: Long,
        val ttfaMs: Long,
        val totalMs: Long,
        val spokenNormMs: Long = 0,
        val ttsNormMs: Long = 0,
        val ttsRtf: Double = 0.0,
        val asrAudioMs: Long = 0,
        val asrFinalizeLatencyMs: Long = 0,
        val asrRtf: Double = 0.0,
    )

    /** One raw ASR event (partial or final segment) as emitted by the streaming recognizer. */
    data class AsrEntry(
        val tElapsedMs: Long,
        val segmentIndex: Int,
        val isFinal: Boolean,
        val reason: FinalReason?,
        val text: String,
    )

    /** One high-level interpreter workflow event: session, capture, release, MT/TTS, UI. */
    data class WorkflowEntry(
        val tElapsedMs: Long,
        val stage: String,
        val detail: String,
    )

    private val _turns = MutableStateFlow<List<TurnEntry>>(emptyList())
    val turns: StateFlow<List<TurnEntry>> = _turns.asStateFlow()

    private val _asrEvents = MutableStateFlow<List<AsrEntry>>(emptyList())
    val asrEvents: StateFlow<List<AsrEntry>> = _asrEvents.asStateFlow()

    private val _workflowEvents = MutableStateFlow<List<WorkflowEntry>>(emptyList())
    val workflowEvents: StateFlow<List<WorkflowEntry>> = _workflowEvents.asStateFlow()

    private var turnCounter = 0
    private val startElapsed = SystemClock.elapsedRealtime()

    private fun now(): Long = SystemClock.elapsedRealtime() - startElapsed

    @Synchronized
    fun addTurn(turn: TurnResult) {
        turnCounter += 1
        val entry = TurnEntry(
            index = turnCounter,
            tElapsedMs = now(),
            rawSrcText = turn.rawSrcText,
            srcText = turn.srcText,
            tgtText = turn.tgtText,
            ttsInputText = turn.ttsInputText,
            src = turn.src,
            tgt = turn.tgt,
            asrMs = turn.asrMs,
            mtMs = turn.mtMs,
            ttsMs = turn.ttsMs,
            ttfaMs = turn.ttfaMs,
            totalMs = turn.totalMs,
            spokenNormMs = turn.spokenNormMs,
            ttsNormMs = turn.ttsNormMs,
            ttsRtf = turn.ttsRtf,
            asrAudioMs = turn.asrAudioMs,
            asrFinalizeLatencyMs = turn.asrFinalizeLatencyMs,
            asrRtf = turn.asrRtf,
        )
        _turns.value = (_turns.value + entry).takeLast(MAX_TURNS)
    }

    @Synchronized
    fun addAsrEvent(segmentIndex: Int, isFinal: Boolean, reason: FinalReason?, text: String) {
        val entry = AsrEntry(now(), segmentIndex, isFinal, reason, text)
        _asrEvents.value = (_asrEvents.value + entry).takeLast(MAX_EVENTS)
    }

    @Synchronized
    fun addWorkflow(stage: String, detail: String) {
        val entry = WorkflowEntry(now(), stage, detail)
        _workflowEvents.value = (_workflowEvents.value + entry).takeLast(MAX_EVENTS)
    }

    @Synchronized
    fun clear() {
        _turns.value = emptyList()
        _asrEvents.value = emptyList()
        _workflowEvents.value = emptyList()
        turnCounter = 0
    }
}
