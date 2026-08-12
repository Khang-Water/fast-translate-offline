package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class SentencePieceUnigramTest {
    @Test
    fun matchesPinnedMarianTokenizers() {
        for (model in listOf("en_vi", "vi_en", "en_zh", "zh_en")) {
            val dir = File("src/main/assets/models/mt/$model")
            val surfaceIds = parseVocab(File(dir, "vocab.json").readText())
            val eos = Regex("\"eos_token_id\"\\s*:\\s*(\\d+)")
                .find(File(dir, "config.json").readText())!!.groupValues[1].toLong()
            val tokenizer = File(dir, "source_spm.tsv").bufferedReader().useLines {
                SentencePieceUnigram.load(it, surfaceIds.getValue("<unk>"), surfaceIds)
            }
            val fixture = javaClass.classLoader!!.getResource("mt_tokenizer/$model.tsv")!!
            for (line in File(fixture.toURI()).readLines()) {
                val tab = line.indexOf('\t')
                val text = line.substring(0, tab)
                val expected = line.substring(tab + 1).split(' ').map(String::toLong)
                val actual = tokenizer.encode(text).toMutableList().apply { add(eos) }
                assertEquals("$model: $text", expected, actual)
            }
        }
    }

    private fun parseVocab(json: String): Map<String, Long> =
        Regex("\"((?:\\\\.|[^\"\\\\])*)\"\\s*:\\s*(\\d+)").findAll(json).associate {
            unescapeJson(it.groupValues[1]) to it.groupValues[2].toLong()
        }

    private fun unescapeJson(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val char = value[index++]
            if (char != '\\') {
                out.append(char)
                continue
            }
            when (val escaped = value[index++]) {
                'u' -> {
                    out.append(value.substring(index, index + 4).toInt(16).toChar())
                    index += 4
                }
                'b' -> out.append('\b')
                'f' -> out.append('\u000c')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                else -> out.append(escaped)
            }
        }
        return out.toString()
    }
}
