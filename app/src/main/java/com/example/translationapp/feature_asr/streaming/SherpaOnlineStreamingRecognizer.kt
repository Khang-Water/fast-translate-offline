package com.example.translationapp.feature_asr.streaming

import android.content.res.AssetManager
import com.example.translationapp.engine.InferenceThreadPolicy
import com.example.translationapp.feature_asr.runtime.SherpaStreamingModelConfig
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

class SherpaOnlineStreamingRecognizer(
    assetManager: AssetManager,
    private val config: SherpaStreamingModelConfig,
) : StreamingAsrRecognizer {
    private val recognizer = OnlineRecognizer(
        assetManager = assetManager,
        config = onlineRecognizerConfig(),
    )
    private var stream: OnlineStream = recognizer.createStream()
    // inputFinished() poisons the stream (no more audio accepted), so the next reset()
    // must rebuild it instead of the cheap in-place reset.
    private var inputDone = false
    // Set once release() frees the native recognizer/stream. A flow switch can release
    // this recognizer while a dying ASR session is still feeding PCM or resetting on it;
    // touching the freed native handle is a use-after-free -> SIGSEGV. All native-touching
    // methods share this object's monitor, so guarding on the flag makes post-release
    // calls safe no-ops.
    private var released = false

    @Synchronized
    override fun warmUp() {
        acceptPcm(ShortArray(WARM_UP_SAMPLES), WARM_UP_SAMPLE_RATE)
        reset()
    }

    @Synchronized
    override fun acceptPcm(pcm: ShortArray, sampleRate: Int): StreamingRecognitionResult? {
        if (released || pcm.isEmpty()) return null
        stream.acceptWaveform(pcm.toFloatPcm(), sampleRate)
        decodeReadyFrames()
        return currentResult()
    }

    @Synchronized
    override fun inputFinished(): StreamingRecognitionResult? {
        if (released) return null
        stream.inputFinished()
        inputDone = true
        decodeReadyFrames()
        return currentResult()
    }

    @Synchronized
    override fun reset() {
        if (released) return
        if (inputDone) {
            stream.release()
            stream = recognizer.createStream()
            inputDone = false
        } else {
            // In-place reset (sherpa endpoint convention): clears the hypothesis and
            // endpoint state but KEEPS the feature pipeline, so audio buffered after the
            // finalized text (frames not yet decoded) carries into the next segment.
            // Releasing + recreating the stream here dropped that tail -> words lost at
            // segment boundaries.
            recognizer.reset(stream)
        }
    }

    @Synchronized
    override fun release() {
        if (released) return
        released = true
        stream.release()
        recognizer.release()
    }

    private fun decodeReadyFrames() {
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
        }
    }

    private fun currentResult(): StreamingRecognitionResult? {
        val text = recognizer.getResult(stream).text.trim()
        if (text.isEmpty()) return null
        return StreamingRecognitionResult(
            text = text,
            endpoint = recognizer.isEndpoint(stream),
        )
    }

    private fun onlineRecognizerConfig(): OnlineRecognizerConfig =
        OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80, dither = 0.0f),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = config.assetPath(config.encoder),
                    decoder = config.assetPath(config.decoder),
                    joiner = config.assetPath(config.joiner),
                ),
                tokens = config.assetPath(config.tokens),
                numThreads = InferenceThreadPolicy.asr,
                modelType = config.modelType,
                modelingUnit = config.modelingUnit,
                bpeVocab = config.bpeModel.takeIf { it.isNotEmpty() }?.let { config.assetPath(it) } ?: "",
            ),
            enableEndpoint = true,
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(mustContainNonSilence = false, minTrailingSilence = 2.4f, minUtteranceLength = 0.0f),
                rule2 = EndpointRule(mustContainNonSilence = true, minTrailingSilence = 0.6f, minUtteranceLength = 0.0f),
                rule3 = EndpointRule(mustContainNonSilence = false, minTrailingSilence = 0.0f, minUtteranceLength = 20.0f),
            ),
        )

    private fun ShortArray.toFloatPcm(): FloatArray =
        FloatArray(size) { i -> this[i] / 32768.0f }

    private companion object {
        const val WARM_UP_SAMPLE_RATE = 16_000
        const val WARM_UP_SAMPLES = WARM_UP_SAMPLE_RATE / 5
    }
}
