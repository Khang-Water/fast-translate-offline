package com.example.translationapp.engine

internal data class InferenceThreadBudget(
    val asr: Int,
    val ort: Int,
    val tts: Int,
)

internal object InferenceThreadPolicy {
    private val budget = forCpuCount(Runtime.getRuntime().availableProcessors())

    val asr: Int get() = budget.asr
    val ort: Int get() = budget.ort
    val tts: Int get() = budget.tts

    @androidx.annotation.VisibleForTesting
    internal fun forCpuCount(cpuCount: Int): InferenceThreadBudget = when {
        cpuCount <= 2 -> InferenceThreadBudget(asr = 1, ort = 1, tts = 1)
        cpuCount <= 4 -> InferenceThreadBudget(asr = 1, ort = 1, tts = 2)
        cpuCount <= 6 -> InferenceThreadBudget(asr = 2, ort = 1, tts = 2)
        else -> InferenceThreadBudget(asr = 2, ort = 2, tts = 4)
    }
}
