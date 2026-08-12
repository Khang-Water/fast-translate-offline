package com.example.translationapp.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineRuntimeDeviceSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun allSiteTranslationDirectionsLoadOffline() {
        val cases = listOf(
            Triple(Lang.VI, Lang.EN, "Cẩn thận xe nâng phía trước"),
            Triple(Lang.EN, Lang.VI, "Forklift ahead, keep clear"),
            Triple(Lang.EN, Lang.ZH, "Forklift ahead, keep clear"),
            Triple(Lang.ZH, Lang.EN, "前方有叉车，请保持距离"),
            Triple(Lang.VI, Lang.ZH, "Cẩn thận xe nâng phía trước"),
            Triple(Lang.ZH, Lang.VI, "前方有叉车，请保持距离"),
        )
        val translator = OnnxTranslator(context)
        try {
            cases.forEach { (source, target, text) ->
                val result = translator.translate(text, source, target)
                println("MT $source->$target (${result.latencyMs} ms): ${result.text}")
                assertTrue("Blank MT output for $source->$target", result.text.isNotBlank())
                translator.releaseExcept(emptyList())
            }
        } finally {
            translator.close()
        }
    }

    @Test
    fun vietnameseEnglishMtPreservesCriticalValues() {
        val translator = OnnxTranslator(context)
        try {
            val currencyCases = listOf("1.200.000 đồng", "1200000 VND")
            currencyCases.forEach { input ->
                val output = translator.translate(input, Lang.VI, Lang.EN).text
                println("MT VI->EN: $input = $output")
                val compact = output.replace(",", "").replace(".", "").replace(" ", "").lowercase()
                assertTrue("Magnitude lost: $input = $output", "1200000" in compact)
                assertTrue(
                    "VND currency lost: $input = $output",
                    listOf("vnd", "dong", "đồng").any { it in output.lowercase() },
                )
                assertFalse("VND changed to USD: $input = $output", '$' in output)
            }

            val dollars = translator.translate("$500", Lang.VI, Lang.EN).text
            println("MT VI->EN: $500 = $dollars")
            assertTrue("Dollar amount lost: $dollars", "500" in dollars)
            assertTrue(
                "Dollar currency lost: $dollars",
                '$' in dollars || listOf("usd", "dollar").any { it in dollars.lowercase() },
            )

            val room = translator.translate("phòng số 402 cho 3 người", Lang.VI, Lang.EN).text
            println("MT VI->EN: phòng số 402 cho 3 người = $room")
            assertTrue("Room number lost: $room", "402" in room)
            assertTrue("Guest count lost: $room", "3" in room || "three" in room.lowercase())
        } finally {
            translator.close()
        }
    }

    @Test
    fun vietnameseEnglishMtUsesConstructionTerms() {
        val cases = listOf(
            "cẩn thận xe nâng phía trước" to listOf("forklift"),
            "dừng xe nâng số 3 tại khu vực A2" to listOf("forklift", "3", "A2"),
            "kiểm tra giàn giáo ở tầng 4" to listOf("scaffolding", "4"),
            "đeo mũ bảo hộ và áo phản quang" to listOf("hard hat", "high-visibility vest"),
            "không đứng dưới tải đang treo" to listOf("suspended load"),
            "tắt nguồn điện trước khi sửa máy" to listOf("power", "machine"),
        )
        val translator = OnnxTranslator(context)
        try {
            cases.forEach { (input, expected) ->
                val output = translator.translate(input, Lang.VI, Lang.EN).text
                println("MT VI->EN: $input = $output")
                expected.forEach { term ->
                    assertTrue(
                        "Construction term '$term' lost: $input = $output",
                        term.lowercase() in output.lowercase(),
                    )
                }
            }
        } finally {
            translator.close()
        }
    }

    @Test
    fun allSiteVoicesSynthesizeOffline() {
        val tts = TtsEngineSherpa(context)
        val texts = mapOf(Lang.VI to "Cẩn thận", Lang.EN to "Caution", Lang.ZH to "小心")
        try {
            texts.forEach { (language, text) ->
                val result = tts.synthesize(text, language)
                println("TTS $language (${result.latencyMs} ms): ${result.pcm.size} samples")
                assertTrue("No TTS audio for $language", result.pcm.isNotEmpty())
                assertTrue("Invalid TTS sample rate for $language", result.sampleRate > 0)
                tts.releaseAll()
            }
        } finally {
            tts.releaseAll()
        }
    }
}
