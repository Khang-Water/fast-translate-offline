package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSegmenterTest {
    @Test
    fun splitsChineseAtSentencePunctuationWithoutWhitespace() {
        val first = "你好，这是中文语音合成测试。"
        val second = "第二句话用于验证中文断句。"

        // firstMax đủ chứa câu 1 (14 chars) để test đúng ý đồ: tách CÂU tại 。
        val segments = TextSegmenter.segment(first + second, firstMax = 20)

        assertTrue(segments.first().endsWith("。"))
        assertEquals(first + second, segments.joinToString(""))
    }

    @Test
    fun splitSentencesKeepsTerminatorsAndDropsBlanks() {
        val sentences = TextSegmenter.splitSentences("Xin chào. Hẹn gặp lại!  ")

        assertEquals(listOf("Xin chào.", "Hẹn gặp lại!"), sentences)
    }

    @Test
    fun splitSentencesOnBlankReturnsEmpty() {
        assertEquals(emptyList<String>(), TextSegmenter.splitSentences("   "))
    }

    @Test
    fun splitSentencesKeepsDecimalsAndVersionsIntact() {
        // Regression: \s* cũ match chuỗi rỗng -> "3.5" tách "3."+"5" -> norm VI đọc
        // sai số ("ba chấm" + "năm" thay vì "ba phẩy năm").
        assertEquals(
            listOf("Giá 3.5 triệu đồng."),
            TextSegmenter.splitSentences("Giá 3.5 triệu đồng."),
        )
        assertEquals(
            listOf("The invoice total is \$1,249.50, with a 15% discount."),
            TextSegmenter.splitSentences("The invoice total is \$1,249.50, with a 15% discount."),
        )
        assertEquals(
            listOf("Version 2.0.1 released."),
            TextSegmenter.splitSentences("Version 2.0.1 released."),
        )
    }

    @Test
    fun splitSentencesGroupsAsciiEllipsis() {
        assertEquals(
            listOf("Wait...", "what happened?"),
            TextSegmenter.splitSentences("Wait... what happened?"),
        )
    }

    @Test
    fun splitSentencesCjkNeedsNoWhitespace() {
        assertEquals(
            listOf("你好。", "再见！"),
            TextSegmenter.splitSentences("你好。再见！"),
        )
    }

    @Test
    fun shortSentenceIsNeverCut() {
        // Prosody fix (nghe tay 2026-06): "What's wrong?" từng bị cắt "What's" +
        // "wrong?" -> ngữ điệu sập. Câu <= firstMax + WHOLE_SLACK phải giữ nguyên.
        assertEquals(listOf("What's wrong?"), TextSegmenter.segment("What's wrong?"))
        assertEquals(listOf("Hẹn gặp lại ngày mai!"), TextSegmenter.segment("Hẹn gặp lại ngày mai!"))
    }

    @Test
    fun longSentencePrefersClauseMarkCut() {
        val text = "Vâng ạ, hệ thống sẽ xử lý giọng nói của bạn và phát lại kết quả ngay sau đây."

        val segments = TextSegmenter.segment(text, firstMax = 12)

        // Dấu phẩy tại vị trí 6 nằm trong budget -> cắt ngay SAU dấu (prosody an toàn).
        assertEquals("Vâng ạ,", segments.first())
        assertEquals(
            text.replace(" ", ""),
            segments.joinToString("") { it.replace(" ", "") },
        )
    }

    @Test
    fun firstMaxParamControlsFirstSegmentBudget() {
        val text = "một hai ba bốn năm sáu bảy tám chín mười"

        val tight = TextSegmenter.segment(text, firstMax = 12)
        val loose = TextSegmenter.segment(text, firstMax = 160)

        // Không có dấu cụm -> cắt khoảng trắng trong budget rộng 2*firstMax.
        assertTrue("first segment too long: '${tight.first()}'", tight.first().length <= 24)
        assertTrue(tight.size >= 2)
        assertEquals(listOf(text), loose)
        // Không mất chữ: ghép lại (modulo whitespace) = input.
        assertEquals(text.replace(" ", ""), tight.joinToString("") { it.replace(" ", "") })
    }

    @Test
    fun tinyFirstBudgetStillProducesShortFirstSegment() {
        // Regression: budget 8 + từ đầu ngắn ("Hệ" < MIN_SEG) từng bị rule gộp nuốt
        // cú cắt -> segment đầu = nguyên câu 86 chars -> TTFA nổ (thấy ở sweep fm08).
        val text = "Hệ thống dịch sẽ xử lý giọng nói của bạn và phát lại kết quả bằng ngôn ngữ đích."

        val segments = TextSegmenter.segment(text, firstMax = 8)

        assertTrue("first segment too long: '${segments.first()}'", segments.first().length <= 16)
        assertTrue(segments.first().length >= 5)
        assertEquals(
            text.replace(" ", ""),
            segments.joinToString("") { it.replace(" ", "") },
        )
    }

    @Test
    fun cjkWithoutClauseMarkStaysWhole() {
        // CJK không khoảng trắng + không dấu cụm: KHÔNG hard-cut giữa từ Hán
        // (phá phát âm) -> lấy nguyên câu, chịu TTFA cao hơn.
        val text = "这个句子完全没有空格也没有逗号所以不能硬切"

        assertEquals(listOf(text), TextSegmenter.segment(text, firstMax = 8))
    }

    @Test
    fun cjkWithClauseMarkCutsAtMark() {
        val text = "你好你好你好，这是一个比较长的中文句子用来验证按逗号切分的行为是否正确。"

        val segments = TextSegmenter.segment(text, firstMax = 12)

        assertEquals("你好你好你好，", segments.first())
        assertEquals(text, segments.joinToString(""))
    }

    @Test
    fun cjkMediumSentenceWithEnumMarkGetsCut() {
        // Regression zh_edge_enum: 22 chữ Hán (3.4s audio) từng được coi "whole" vì
        // slack tính theo latin -> TTFA 508ms dù có '、' để cắt.
        val text = "我喜欢苹果、香蕉、橘子和葡萄这些新鲜的水果。"

        val segments = TextSegmenter.segment(text)

        assertTrue("expected cut, got whole: $segments", segments.size >= 2)
        assertTrue(segments.first().endsWith("、"))
        assertEquals(text, segments.joinToString(""))
    }

    @Test
    fun cjkClauseMarkBeyondFirstMaxStillFound() {
        // Regression zh_edge_numbers: '，' tại index 13 lọt lưới scan [5..12] cũ.
        val text = "今天是2026年1月15日，气温零下7度。"

        val segments = TextSegmenter.segment(text)

        assertEquals("今天是2026年1月15日，", segments.first())
        assertEquals(text, segments.joinToString(""))
    }

    @Test
    fun secondSegmentUsesSmallBudgetToAvoidUnderrun() {
        // Regression vi_edge_long_nocomma: chunk2 = 137 chars synth 2.5s trong khi
        // chunk1 chỉ có 1.4s audio -> underrun. Segment 2 phải <= SECOND_MAX (64).
        val text = "Hệ thống nhận dạng giọng nói tự động chuyển lời nói của người dùng thành " +
            "văn bản rồi dịch sang ngôn ngữ đích và phát lại bằng giọng tổng hợp tự nhiên nhất có thể."

        val segments = TextSegmenter.segment(text)

        assertTrue("need >=3 segments, got ${segments.size}", segments.size >= 3)
        assertTrue("seg2 too long: ${segments[1].length}", segments[1].length <= 64)
        assertEquals(
            text.replace(" ", ""),
            segments.joinToString("") { it.replace(" ", "") },
        )
    }

    // ---- marksOnly (VI): cắt theo dấu, không xé từ ghép ----

    @Test
    fun marksOnlyKeepsMultiSyllableWordTogether() {
        // "chuyên gia" 1 từ ghép, space ở giữa -> KHÔNG được cắt. Không dấu -> nguyên câu.
        val text = "Tôi là chuyên gia kinh tế"
        assertEquals(listOf(text), TextSegmenter.segment(text, marksOnly = true))
    }

    @Test
    fun marksOnlyCutsAtClauseAndSentenceMarks() {
        val text = "Vâng ạ, hệ thống sẽ xử lý giọng nói. Cảm ơn bạn."
        val segments = TextSegmenter.segment(text, marksOnly = true)
        // "Vâng ạ," ghép vào mảnh sau? "Vâng ạ," = 7 ký tự >= MIN_SEG -> giữ riêng.
        assertEquals(
            listOf("Vâng ạ,", "hệ thống sẽ xử lý giọng nói.", "Cảm ơn bạn."),
            segments,
        )
        assertEquals(text.replace(" ", ""), segments.joinToString("") { it.replace(" ", "") })
    }

    @Test
    fun marksOnlyDoesNotSplitDecimalsOrThousands() {
        // Latin dấu chỉ cắt khi sau là space/hết -> "3.5", "1,000" (không space sau) giữ nguyên.
        val text = "Giá 1,000 đồng là 3.5 phần trăm"
        assertEquals(listOf(text), TextSegmenter.segment(text, marksOnly = true))
    }

    @Test
    fun marksOnlyMergesTinyLeadingFragment() {
        // Mảnh đầu cụt "Dạ," (3 < MIN_SEG=5) gộp vào mảnh sau.
        val segments = TextSegmenter.segment("Dạ, tôi hiểu rồi.", marksOnly = true)
        assertEquals(listOf("Dạ, tôi hiểu rồi."), segments)
    }

    @Test
    fun restMaxBudgetPacksWithoutShortFirstCut() {
        // firstMax = REST_MAX: không cắt ngắn segment đầu (dùng cho câu 2 trở đi).
        val sentence = "Câu này dài vừa phải, không cần cắt ngắn segment đầu."

        assertEquals(listOf(sentence), TextSegmenter.segment(sentence, firstMax = TextSegmenter.REST_MAX))
    }
}
