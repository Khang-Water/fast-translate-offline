package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Test thuần cho [VibertCapuRestorer.applyLabels] — không cần ONNX/Context.
 * Nhãn GECToR mô phỏng đúng kiểu model hay sai: viết hoa nhầm số đọc chữ giữa câu.
 */
class VibertCapuRestorerTest {

    private val CAP = "\$TRANSFORM_CASE_CAPITAL"
    private val KEEP = "\$KEEP"
    private val PERIOD = "\$APPEND_."

    private fun apply(words: List<String>, labels: List<String>, punct: Boolean = true) =
        VibertCapuRestorer.applyLabels(words, labels, punct)

    @Test
    fun lowercasesNumberWordCapitalizedMidSentence() {
        // "tôi sinh năm hai không không bốn" — model viết hoa nhầm "Không"/"Bốn" giữa câu.
        val words = listOf("tôi", "sinh", "năm", "hai", "không", "không", "bốn")
        val labels = listOf(CAP, KEEP, KEEP, KEEP, CAP, CAP, CAP)
        assertEquals("Tôi sinh năm hai không không bốn", apply(words, labels))
    }

    @Test
    fun keepsNumberWordCapitalAtSentenceStart() {
        // "Bốn người đến." — đầu câu, viết hoa đúng.
        val words = listOf("bốn", "người", "đến")
        val labels = listOf(CAP, KEEP, PERIOD)
        assertEquals("Bốn người đến.", apply(words, labels))
    }

    @Test
    fun keepsNumberWordCapitalAfterSentenceEnd() {
        // Sau dấu chấm -> đầu câu mới, giữ hoa "Năm".
        val words = listOf("rồi", "năm", "người", "đi")
        val labels = listOf(PERIOD, CAP, KEEP, KEEP)
        assertEquals("rồi. Năm người đi", apply(words, labels))
    }

    @Test
    fun keepsBirthOrderNameAfterKinshipTitle() {
        // "anh Tư", "chị Hai" — tên thứ bậc, giữ hoa.
        val words = listOf("gọi", "anh", "tư", "và", "chị", "hai")
        val labels = listOf(KEEP, KEEP, CAP, KEEP, KEEP, CAP)
        assertEquals("gọi anh Tư và chị Hai", apply(words, labels))
    }

    @Test
    fun lowercasesNumberWordEvenWhenModelCapitalizesAfterComma() {
        val words = listOf("đến", "lúc", "ba", "giờ", "bốn", "người")
        val labels = listOf(KEEP, KEEP, KEEP, "\$APPEND_,", CAP, KEEP)
        assertEquals("đến lúc ba giờ, bốn người", apply(words, labels))
    }

    @Test
    fun doesNotTouchNonNumberProperNouns() {
        // Danh từ riêng thật vẫn được viết hoa giữa câu.
        val words = listOf("tôi", "ở", "hà", "nội")
        val labels = listOf(CAP, KEEP, CAP, CAP)
        assertEquals("Tôi ở Hà Nội", apply(words, labels))
    }

    @Test
    fun mergesSpaceAndAppliesVerbFormVocabulary() {
        val forms = mapOf("không:VB_VBN" to "0", "bờ:VB_VBC" to "B")
        assertEquals(
            "wifi 0 B",
            VibertCapuRestorer.applyLabels(
                listOf("wi", "fi", "không", "bờ"),
                listOf("\$MERGE_SPACE", KEEP, "\$TRANSFORM_VERB_VB_VBN", "\$TRANSFORM_VERB_VB_VBC"),
                applyPunctuation = true,
                verbForms = forms,
            ),
        )
    }
}
