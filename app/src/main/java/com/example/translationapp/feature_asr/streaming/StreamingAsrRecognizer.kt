package com.example.translationapp.feature_asr.streaming

data class StreamingRecognitionResult(
    val text: String,
    val endpoint: Boolean,
)

interface StreamingAsrRecognizer {
    fun warmUp() {}
    fun acceptPcm(pcm: ShortArray, sampleRate: Int): StreamingRecognitionResult?
    fun inputFinished(): StreamingRecognitionResult?
    fun reset()
    fun release()
}
