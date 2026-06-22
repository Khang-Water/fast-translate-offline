package com.example.translationapp.audio

import kotlin.math.sqrt

object MicLevelMeter {
    /**
     * Perceptual level in [0,1] for UI meters and voice/barge-in thresholds. Applies a
     * sqrt() curve + GAIN so quiet speech reads high — good for "is the user talking",
     * WRONG for echo gating (it boosts low-energy echo residual above the gate too).
     */
    fun levelFromPcm(chunk: ShortArray): Float {
        val perceptualLevel = sqrt(rmsFromPcm(chunk))
        return (perceptualLevel * GAIN).coerceIn(0f, 1f)
    }

    /**
     * Linear RMS amplitude in [0,1] (sample/32767), NO perceptual boost. Use this for the
     * AEC double-talk gate: post-AEC echo residual sits at a low linear RMS, so a linear
     * threshold separates it cleanly from real speech. levelFromPcm's sqrt*GAIN curve does
     * not — it lifts echo residual into the pass band and the loop leaks.
     */
    fun rmsFromPcm(chunk: ShortArray): Float {
        if (chunk.isEmpty()) return 0f
        var sumSquares = 0.0
        for (sample in chunk) {
            val normalized = sample / Short.MAX_VALUE.toDouble()
            sumSquares += normalized * normalized
        }
        return sqrt(sumSquares / chunk.size).toFloat().coerceIn(0f, 1f)
    }

    private const val GAIN = 2.8f
}
