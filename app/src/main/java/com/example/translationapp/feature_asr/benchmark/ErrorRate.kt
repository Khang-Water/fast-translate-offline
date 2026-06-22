package com.example.translationapp.feature_asr.benchmark

object ErrorRate {
    fun wordErrorRate(reference: String, hypothesis: String): Double {
        val ref = reference.normalizedWords()
        if (ref.isEmpty()) return 0.0
        return editDistance(ref, hypothesis.normalizedWords()).toDouble() / ref.size
    }

    fun cjkCharacterWordErrorRate(reference: String, hypothesis: String): Double {
        val ref = reference.normalizedChars()
        if (ref.isEmpty()) return 0.0
        return editDistance(ref, hypothesis.normalizedChars()).toDouble() / ref.size
    }

    fun charErrorRate(reference: String, hypothesis: String): Double {
        val ref = reference.normalizedChars()
        if (ref.isEmpty()) return 0.0
        return editDistance(ref, hypothesis.normalizedChars()).toDouble() / ref.size
    }

    private fun String.normalizedWords(): List<String> =
        lowercase()
            .replace(Regex("[\\p{Punct}]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

    private fun String.normalizedChars(): List<Char> =
        lowercase()
            .replace(Regex("\\s+"), "")
            .toList()

    private fun <T> editDistance(a: List<T>, b: List<T>): Int {
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in 0..a.size) dp[i][0] = i
        for (j in 0..b.size) dp[0][j] = j
        for (i in 1..a.size) {
            for (j in 1..b.size) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost,
                )
            }
        }
        return dp[a.size][b.size]
    }
}
