package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Gate C: the Kotlin SentencePiece-BPE tokenizer must produce byte-identical
 * input_ids to the Python reference tokenizer. Fixtures (text -> input_ids) are
 * dumped by scripts/spoken_norm_export/export_tokenizer_assets.py.
 */
class SpmBpeTokenizerTest {

    private val vocabFile = File("src/main/assets/models/norm/vi-spoken/spm_vocab.tsv")

    private fun loadTokenizer(): SpmBpeTokenizer =
        vocabFile.bufferedReader().useLines { SpmBpeTokenizer.load(it) }

    private fun fixtures(): List<Pair<String, LongArray>> {
        val url = javaClass.classLoader!!.getResource("spoken_norm/tok_fixtures.tsv")!!
        return File(url.toURI()).readLines().filter { it.isNotBlank() }.map { line ->
            val tab = line.indexOf('\t')
            val text = line.substring(0, tab)
            val ids = line.substring(tab + 1).trim().split(' ').map { it.toLong() }.toLongArray()
            text to ids
        }
    }

    @Test
    fun matchesPythonTokenizerOnFixtures() {
        // The 1.4MB vocab asset must be present (built by the export script). Skip
        // (don't fail) the unit test when assets haven't been fetched on this machine.
        assumeTrue("spm_vocab.tsv missing — run export script", vocabFile.exists())
        val tok = loadTokenizer()
        for ((text, expected) in fixtures()) {
            assertEquals("ids for: $text", expected.toList(), tok.encode(text).toList())
        }
    }

    @Test
    fun roundTripsPiecesThroughDecode() {
        assumeTrue(vocabFile.exists())
        val tok = loadTokenizer()
        // "hai tám tháng tư" -> ids -> drop <s>/</s> -> decode should recover spacing
        val ids = tok.encode("hai tám tháng tư").drop(1).dropLast(1)
        assertEquals("hai tám tháng tư", tok.decodeIds(ids))
    }
}
