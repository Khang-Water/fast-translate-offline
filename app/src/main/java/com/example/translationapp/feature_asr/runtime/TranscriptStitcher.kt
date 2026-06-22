package com.example.translationapp.feature_asr.runtime

class TranscriptStitcher {
    fun stitch(committed: String, next: String): String {
        val left = committed.trim()
        val right = next.trim()
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left

        val leftWords = left.split(Regex("\\s+"))
        val rightWords = right.split(Regex("\\s+"))
        val maxOverlap = minOf(leftWords.size, rightWords.size, MAX_OVERLAP_WORDS)

        for (n in maxOverlap downTo 1) {
            val suffix = leftWords.takeLast(n).joinToString(" ").normalizedForMatch()
            val prefix = rightWords.take(n).joinToString(" ").normalizedForMatch()
            if (suffix == prefix) {
                return (leftWords + rightWords.drop(n)).joinToString(" ").trim()
            }
        }

        return "$left $right".trim()
    }

    private fun String.normalizedForMatch(): String =
        lowercase()
            .replace(Regex("[\\p{Punct}]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private companion object {
        const val MAX_OVERLAP_WORDS = 16
    }
}

