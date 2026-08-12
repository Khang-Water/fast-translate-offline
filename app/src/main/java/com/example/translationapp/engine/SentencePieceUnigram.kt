package com.example.translationapp.engine

import java.text.Normalizer

/** Minimal SentencePiece unigram encoder for bundled Marian source tokenizers. */
internal class SentencePieceUnigram private constructor(
    private val pieces: Map<String, Piece>,
    private val surfaceIds: Map<String, Long>,
    private val unknownId: Long,
    private val unknownScore: Double,
    private val maxPieceCodePoints: Int,
) {
    private data class Piece(val id: Long, val score: Double)
    private data class Step(val start: Int, val end: Int, val id: Long)

    fun encode(text: String): LongArray {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return LongArray(0)
        val offsets = codePointOffsets(normalized)
        val count = offsets.size - 1
        val best = DoubleArray(count + 1) { Double.NEGATIVE_INFINITY }
        val previous = IntArray(count + 1) { -1 }
        val ids = LongArray(count + 1) { unknownId }
        best[0] = 0.0

        for (start in 0 until count) {
            if (best[start] == Double.NEGATIVE_INFINITY) continue
            var foundSingle = false
            val limit = minOf(count, start + maxPieceCodePoints)
            for (end in start + 1..limit) {
                val piece = pieces[normalized.substring(offsets[start], offsets[end])] ?: continue
                if (end == start + 1) foundSingle = true
                update(end, start, piece.id, best[start] + piece.score, best, previous, ids)
            }
            if (!foundSingle) {
                update(start + 1, start, unknownId, best[start] + unknownScore, best, previous, ids)
            }
        }

        val reversed = ArrayList<Step>()
        var position = count
        while (position > 0) {
            val start = previous[position]
            reversed.add(Step(start, position, ids[position]))
            position = start
            check(position >= 0) { "SentencePiece path missing at $position" }
        }
        reversed.reverse()
        val result = ArrayList<Long>(reversed.size)
        var index = 0
        while (index < reversed.size) {
            val step = reversed[index]
            if (step.id != unknownId) {
                result.add(step.id)
                index++
                continue
            }
            var end = step.end
            while (index + 1 < reversed.size && reversed[index + 1].id == unknownId) {
                index++
                end = reversed[index].end
            }
            val surface = normalized.substring(offsets[step.start], offsets[end])
            result.add(surfaceIds[surface] ?: unknownId)
            index++
        }
        return result.toLongArray()
    }

    private fun update(
        end: Int,
        start: Int,
        id: Long,
        score: Double,
        best: DoubleArray,
        previous: IntArray,
        ids: LongArray,
    ) {
        if (score > best[end]) {
            best[end] = score
            previous[end] = start
            ids[end] = id
        }
    }

    private fun normalize(text: String): String {
        val nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val out = StringBuilder(nfkc.length + 1)
        var pendingSpace = true // SentencePiece add_dummy_prefix.
        var index = 0
        while (index < nfkc.length) {
            val codePoint = nfkc.codePointAt(index)
            index += Character.charCount(codePoint)
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                if (out.isNotEmpty()) pendingSpace = true
                continue
            }
            if (pendingSpace) out.append(SPACE)
            out.appendCodePoint(codePoint)
            pendingSpace = false
        }
        return out.toString()
    }

    private fun codePointOffsets(value: String): IntArray {
        val result = IntArray(value.codePointCount(0, value.length) + 1)
        var charOffset = 0
        for (index in 1 until result.size) {
            charOffset += Character.charCount(value.codePointAt(charOffset))
            result[index] = charOffset
        }
        return result
    }

    internal companion object {
        private const val SPACE = '▁'

        fun load(
            lines: Sequence<String>,
            unknownId: Long,
            surfaceIds: Map<String, Long> = emptyMap(),
        ): SentencePieceUnigram {
            val pieces = HashMap<String, Piece>(1 shl 15)
            var minScore = Double.POSITIVE_INFINITY
            var maxCodePoints = 1
            for (line in lines) {
                val lastTab = line.lastIndexOf('\t')
                val firstTab = line.lastIndexOf('\t', lastTab - 1)
                if (firstTab <= 0 || lastTab <= firstTab) continue
                val text = line.substring(0, firstTab)
                val score = line.substring(firstTab + 1, lastTab).toDouble()
                val id = line.substring(lastTab + 1).toLong()
                pieces[text] = Piece(id, score)
                if (score < minScore) minScore = score
                maxCodePoints = maxOf(maxCodePoints, text.codePointCount(0, text.length))
            }
            require(pieces.isNotEmpty()) { "empty SentencePiece vocabulary" }
            return SentencePieceUnigram(pieces, surfaceIds, unknownId, minScore - 10.0, maxCodePoints)
        }
    }
}
