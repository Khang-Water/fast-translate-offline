package com.example.translationapp.feature_asr.streaming

import android.util.Log
import com.example.translationapp.engine.AsrResult
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.AsrRegistry

class StreamingAsrSession(
    private val lang: Lang,
    private val registry: AsrRegistry?,
    private val transcriptCache: StreamingTranscriptCache,
    private val onEvent: (StreamingAsrEvent) -> Unit,
    private val recognizerFactory: (Lang) -> StreamingAsrRecognizer = {
        requireNotNull(registry) { "AsrRegistry is required without a custom streaming recognizerFactory" }
            .getStreamingRecognizer(it)
    },
    private val turnDetector: SemanticTurnDetector? = null,
    private val eventLogger: (StreamingAsrEvent) -> Unit = ::logStreamingEvent,
) {
    private val recognizerHolder = lazy { recognizerFactory(lang) }
    private val recognizer: StreamingAsrRecognizer get() = recognizerHolder.value
    private val finalizedText = mutableListOf<String>()
    private var lastPartial = ""
    private var totalSamples = 0
    private var sampleRate = 16_000
    // Wall-clock decode time across the whole session (returned by finish()).
    private var totalInferenceMs = 0L
    // Wall-clock decode time for the CURRENT (still-open) segment; reset to 0 on each final event.
    private var segmentComputeMs = 0L
    private val recognizerLock = Any()

    private val controller = StreamingSegmentController(
        lang = lang,
        turnDetector = turnDetector,
        onEvent = { event ->
            val emittedEvent = if (event.isFinal) {
                // The controller fills audioMs + finalizeLatencyMs; the session is the only place
                // that knows decode compute, so it folds computeMs in here.
                val enriched = event.copy(
                    metrics = (event.metrics ?: AsrSegmentMetrics())
                        .copy(computeMs = segmentComputeMs),
                )
                segmentComputeMs = 0L
                finalizedText.add(enriched.text)
                recognizer.reset()
                enriched
            } else {
                lastPartial = event.text
                event
            }
            transcriptCache.append(emittedEvent)
            eventLogger(emittedEvent)
            onEvent(emittedEvent)
        },
    )

    fun prepare() {
        synchronized(recognizerLock) {
            recognizer.reset()
        }
    }

    fun acceptPcm(chunk: ShortArray, inputSampleRate: Int) {
        synchronized(recognizerLock) {
            sampleRate = inputSampleRate
            totalSamples += chunk.size
            val nowMs = audioMs()
            val start = System.nanoTime()
            val result = recognizer.acceptPcm(chunk, inputSampleRate)
            addCompute(start)
            result?.let { controller.onRecognizerText(it.text, nowMs, it.endpoint) }
        }
    }

    fun finish(): AsrResult {
        synchronized(recognizerLock) {
            val nowMs = audioMs()
            feedFinalSilence(nowMs)
            val start = System.nanoTime()
            val result = recognizer.inputFinished()
            addCompute(start)
            result?.let { controller.onRecognizerText(it.text, nowMs, endpoint = true) }
            controller.flush(nowMs)

            val streamingText = finalizedText.joinToString(separator = " ").ifBlank { lastPartial }.trim()
            val text = streamingText
            recognizer.reset()
            return AsrResult(text = text, lang = lang, latencyMs = totalInferenceMs)
        }
    }

    fun discard() {
        synchronized(recognizerLock) {
            if (recognizerHolder.isInitialized()) {
                recognizer.reset()
            }
            controller.discardPartial(audioMs())
            finalizedText.clear()
            lastPartial = ""
            totalSamples = 0
            totalInferenceMs = 0L
            segmentComputeMs = 0L
        }
    }

    fun release() {
        synchronized(recognizerLock) {
            if (registry == null && recognizerHolder.isInitialized()) {
                recognizer.release()
            }
        }
    }

    private fun audioMs(): Long =
        if (sampleRate > 0) totalSamples * 1000L / sampleRate else 0L

    /** Accumulate decode wall-time into both the session total and the current-segment counter. */
    private fun addCompute(startNanos: Long) {
        val dt = (System.nanoTime() - startNanos) / 1_000_000
        totalInferenceMs += dt
        segmentComputeMs += dt
    }

    private fun feedFinalSilence(nowMs: Long) {
        if (totalSamples <= 0 || sampleRate <= 0) return

        val samples = sampleRate * FINAL_SILENCE_MS / 1_000
        if (samples <= 0) return

        val start = System.nanoTime()
        val result = recognizer.acceptPcm(ShortArray(samples), sampleRate)
        addCompute(start)
        result?.let { controller.onRecognizerText(it.text, nowMs, it.endpoint) }
    }

    companion object {
        private const val FINAL_SILENCE_MS = 500

        private fun logStreamingEvent(event: StreamingAsrEvent) {
            if (event.isFinal) {
                val m = event.metrics
                Log.i(
                    "Metrics",
                    "ASR final segment=${event.segmentIndex} reason=${event.reason} " +
                        "audio=${m?.audioMs ?: 0}ms compute=${m?.computeMs ?: 0}ms " +
                        "finalizeLatency=${m?.finalizeLatencyMs ?: 0}ms text=${event.text}",
                )
                event.mtSignal?.let {
                    Log.i("Metrics", "MT signal segment=${it.segmentIndex} text=${it.text}")
                }
            } else {
                Log.i("Metrics", "ASR partial segment=${event.segmentIndex} text=${event.text}")
            }
        }
    }
}
