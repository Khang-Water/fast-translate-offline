package com.example.translationapp.pipeline

import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.streaming.FinalReason
import com.example.translationapp.feature_asr.streaming.MtInputSignal

data class MtContextSegment(
    val text: String,
    val lang: Lang,
    val startMs: Long,
    val endMs: Long,
    val sourceSegmentIndexes: List<Int>,
    val reason: MtContextFlushReason,
)

enum class MtContextFlushReason {
    ReadyContext,
    SentenceEnd,
    MaxDuration,
    UserStop,
}

class MtContextBuffer(
    private val minWords: Int = DEFAULT_MIN_WORDS,
    private val maxContextMs: Long = DEFAULT_MAX_CONTEXT_MS,
) {
    private val pending = mutableListOf<MtInputSignal>()

    fun accept(signal: MtInputSignal, reason: FinalReason?): MtContextSegment? {
        val normalized = signal.copy(text = normalizeText(signal.text))
        if (normalized.text.isEmpty()) return null

        pending.add(normalized)

        val combined = combinedText()
        val durationMs = pendingEndMs() - pendingStartMs()
        val flushReason = when {
            hasSentenceEnd(combined) -> MtContextFlushReason.SentenceEnd
            maxContextMs > 0 && durationMs >= maxContextMs -> MtContextFlushReason.MaxDuration
            isReadyContext(combined, normalized.lang, reason) -> MtContextFlushReason.ReadyContext
            else -> null
        }

        return flushReason?.let { drain(it) }
    }

    fun flush(nowMs: Long): MtContextSegment? {
        if (pending.isEmpty()) return null
        val last = pending.last()
        pending[pending.lastIndex] = last.copy(endMs = maxOf(last.endMs, nowMs))
        return drain(MtContextFlushReason.UserStop)
    }

    private fun isReadyContext(text: String, lang: Lang, reason: FinalReason?): Boolean {
        if (wordCount(text) < minWords) return false
        if (endsWithWeakWord(text, lang)) return false
        return reason != FinalReason.Flush
    }

    private fun drain(reason: MtContextFlushReason): MtContextSegment {
        val first = pending.first()
        val output = MtContextSegment(
            text = combinedText(),
            lang = first.lang,
            startMs = pendingStartMs(),
            endMs = pendingEndMs(),
            sourceSegmentIndexes = pending.map { it.segmentIndex },
            reason = reason,
        )
        pending.clear()
        return output
    }

    private fun combinedText(): String =
        pending.joinToString(separator = " ") { it.text }.replace(Regex("\\s+"), " ").trim()

    private fun pendingStartMs(): Long = pending.firstOrNull()?.startMs ?: 0L

    private fun pendingEndMs(): Long = pending.lastOrNull()?.endMs ?: 0L

    private fun normalizeText(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    private fun hasSentenceEnd(text: String): Boolean = text.trimEnd().endsWithSentencePunctuation()

    private fun String.endsWithSentencePunctuation(): Boolean =
        lastOrNull() == '.' || lastOrNull() == '?' || lastOrNull() == '!'

    private fun wordCount(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    private fun endsWithWeakWord(text: String, lang: Lang): Boolean {
        val last = text.trim()
            .trimEnd('.', '?', '!', ',', ';', ':')
            .split(Regex("\\s+"))
            .lastOrNull()
            ?.lowercase()
            ?: return false
        return when (lang) {
            Lang.EN -> last in WEAK_EN_ENDING_WORDS
            Lang.VI -> last in WEAK_VI_ENDING_WORDS
            Lang.ZH -> false
        }
    }

    companion object {
        const val DEFAULT_MIN_WORDS = 7
        const val DEFAULT_MAX_CONTEXT_MS = 10_000L

        private val WEAK_EN_ENDING_WORDS = setOf(
            "a",
            "an",
            "and",
            "are",
            "as",
            "at",
            "because",
            "be",
            "been",
            "being",
            "but",
            "did",
            "do",
            "does",
            "for",
            "from",
            "had",
            "has",
            "have",
            "if",
            "in",
            "is",
            "it",
            "not",
            "of",
            "on",
            "or",
            "that",
            "the",
            "there",
            "these",
            "this",
            "to",
            "was",
            "were",
            "what",
            "when",
            "where",
            "which",
            "who",
            "with",
        )

        private val WEAK_VI_ENDING_WORDS = setOf(
            "bằng",
            "bởi",
            "các",
            "cho",
            "của",
            "để",
            "đến",
            "hoặc",
            "khi",
            "là",
            "mà",
            "một",
            "này",
            "nếu",
            "những",
            "ở",
            "rằng",
            "thì",
            "trong",
            "và",
            "về",
            "với",
        )
    }
}
