package com.example.translationapp.feature_asr.runtime

import java.util.Locale

data class AsrMetrics(
    val language: String,
    val audioMs: Long,
    val inferenceMs: Long,
    val modelLoadMs: Long = 0L,
    val ramMb: Long? = null,
    val cpuPercent: Float? = null,
    val transcriptLength: Int = 0,
) {
    val rtf: Double get() = if (audioMs > 0) inferenceMs.toDouble() / audioMs else 0.0

    fun toLogLine(): String =
        "ASR lang=$language audio=${audioMs}ms " +
            "load=${modelLoadMs}ms infer=${inferenceMs}ms " +
            "rtf=${String.format(Locale.US, "%.2f", rtf)} chars=$transcriptLength"

    fun toDisplayText(): String =
        "Lang: $language\n" +
            "Audio: ${audioMs} ms\n" +
            "Inference: ${inferenceMs} ms\n" +
            "RTF: ${String.format(Locale.US, "%.3f", rtf)}\n" +
            "Model load: ${modelLoadMs} ms\n" +
            "RAM: ${ramMb?.let { "$it MB" } ?: "n/a"}\n" +
            "CPU: ${cpuPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "n/a"}\n" +
            "Transcript chars: $transcriptLength"
}
