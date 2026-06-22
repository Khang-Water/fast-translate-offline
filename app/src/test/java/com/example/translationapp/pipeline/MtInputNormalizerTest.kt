package com.example.translationapp.pipeline

import com.example.translationapp.engine.Lang
import org.junit.Assert.assertEquals
import org.junit.Test

class MtInputNormalizerTest {
    @Test
    fun normalizesVietnameseClockPhraseBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "bay gio la ba gio nam muoi lam",
            lang = Lang.VI,
        )

        assertEquals("bay gio la 3:55", normalized)
    }

    @Test
    fun normalizesVietnameseClockPhraseWithToneMarksBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "b\u00e2y gi\u1edd l\u00e0 ba gi\u1edd n\u0103m m\u01b0\u01a1i l\u0103m",
            lang = Lang.VI,
        )

        assertEquals("b\u00e2y gi\u1edd l\u00e0 3:55", normalized)
    }

    @Test
    fun normalizesVietnameseSpokenDigitYearBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "ngày mười hai tháng sáu năm hai không hai sáu",
            lang = Lang.VI,
        )

        assertEquals("June 12, 2026", normalized)
    }

    @Test
    fun normalizesVietnameseMonthBeforeDayOrderBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "tháng sáu ngày mười hai năm hai không hai sáu",
            lang = Lang.VI,
        )

        assertEquals("June 12, 2026", normalized)
    }

    @Test
    fun normalizesVietnamesePhoneLikeDigitSequenceBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "gọi không chín một hai ba bốn năm sáu bảy",
            lang = Lang.VI,
        )

        assertEquals("gọi 091234567", normalized)
    }

    @Test
    fun normalizesVietnameseSafeCardinalFollowersButLeavesOtherNumbers() {
        assertEquals(
            "tôi có 2 người",
            MtInputNormalizer.normalizeForMt("tôi có hai người", Lang.VI),
        )
        assertEquals(
            "tôi thấy hai con mèo",
            MtInputNormalizer.normalizeForMt("tôi thấy hai con mèo", Lang.VI),
        )
    }

    @Test
    fun normalizesUppercaseVietnameseClockPhraseBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "B\u00c2Y GI\u1edc L\u00c0 M\u01af\u1edcI GI\u1edc HAI M\u01af\u01a0I",
            lang = Lang.VI,
        )

        assertEquals("B\u00c2Y GI\u1edc L\u00c0 10:20", normalized)
    }

    @Test
    fun normalizesVietnameseDatePercentCurrencyAndPhoneBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "hen ngay muoi hai thang sau nam hai nghin khong tram hai muoi sau, giam nam muoi phan tram, gia hai muoi nghin dong, goi khong chin mot hai ba bon nam sau bay",
            lang = Lang.VI,
        )

        assertEquals(
            "hen June 12, 2026, giam 50%, gia 20000 VND, goi 091234567",
            normalized,
        )
    }

    @Test
    fun normalizesVietnameseDateWithoutYearToMonthNameBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "hen ngay muoi hai thang sau",
            lang = Lang.VI,
        )

        assertEquals("hen June 12", normalized)
    }

    @Test
    fun normalizesVietnameseTimeWithMinuteMarkerBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "luc ba gio muoi phut",
            lang = Lang.VI,
        )

        assertEquals("luc 3:10", normalized)
    }

    @Test
    fun normalizesVietnameseTimeWithDigitMinuteMarkerBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "luc ba gio 10 phut",
            lang = Lang.VI,
        )

        assertEquals("luc 3:10", normalized)
    }

    @Test
    fun normalizesVietnameseCardinalBeforeSafeNounsBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "co hai muoi ba nguoi va muoi hai lan",
            lang = Lang.VI,
        )

        assertEquals("co 23 nguoi va 12 lan", normalized)
    }

    @Test
    fun normalizesEnglishTimeDatePercentCurrencyPhoneAndCardinalBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "meet at ten twenty on june fifth twenty twenty six with fifty percent discount, twenty dollars, call zero nine one two three four five six seven and bring twenty three people",
            lang = Lang.EN,
        )

        assertEquals(
            "Meet at 10:20 on June 5, 2026 with 50% discount, $20, call 091234567 and bring 23 people.",
            normalized,
        )
    }

    @Test
    fun truecasesEnglishTextForMt() {
        // EN truecase + dấu kết câu cho base opus-mt.
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "hello world",
            lang = Lang.EN,
        )

        assertEquals("Hello world.", normalized)
    }

    // --- Over-conversion guards (must NOT convert) ---

    @Test
    fun doesNotTreatVietnameseLineCountAsMoney() {
        // "hai dòng" = two lines, không phải 2 VND.
        assertEquals("tôi viết hai dòng", MtInputNormalizer.normalizeForMt("tôi viết hai dòng", Lang.VI))
        assertEquals("ba dòng code", MtInputNormalizer.normalizeForMt("ba dòng code", Lang.VI))
    }

    @Test
    fun doesNotTreatVietnameseDongAgreeAsMoney() {
        // "đồng ý" = agree, "đồng hồ" = clock.
        assertEquals("hai đồng ý", MtInputNormalizer.normalizeForMt("hai đồng ý", Lang.VI))
        assertEquals("ba đồng hồ", MtInputNormalizer.normalizeForMt("ba đồng hồ", Lang.VI))
    }

    @Test
    fun doesNotTreatSmallDongAsMoney() {
        // "năm đồng" = 5 < 1000, mơ hồ -> để nguyên.
        assertEquals("năm đồng", MtInputNormalizer.normalizeForMt("năm đồng", Lang.VI))
    }

    @Test
    fun stillNormalizesRealVietnameseMoney() {
        assertEquals("20000 VND", MtInputNormalizer.normalizeForMt("hai mươi nghìn đồng", Lang.VI))
    }

    @Test
    fun moneySpanDoesNotSwallowLeadingNonNumberTokens() {
        // "đồng"(đồng/đồng kim loại) đầu là copper; chỉ "năm trăm nghìn đồng" là 500000 VND.
        // Bug cũ: parseViUnder1000 bỏ qua rác "đồng bán được" -> nuốt thành "Một ký 500000 VND".
        assertEquals(
            "một ký đồng bán được 500000 VND",
            MtInputNormalizer.normalizeForMt("một ký đồng bán được năm trăm nghìn đồng", Lang.VI),
        )
    }

    @Test
    fun moneyRejectsUnparseableTrailingInsteadOfEmittingWrongValue() {
        // "một nghìn rưỡi" (1500) — "rưỡi" sau "nghìn" chưa hỗ trợ. Thà không convert còn hơn
        // ra sai 1000 (bug cũ nuốt "rưỡi"->0). Để nguyên cho MT.
        val out = MtInputNormalizer.normalizeForMt("một nghìn rưỡi đồng", Lang.VI)
        assertEquals("một nghìn rưỡi đồng", out)
    }

    @Test
    fun doesNotTreatVietnameseDurationAsClock() {
        // "ba giờ làm việc" = thời lượng 3 tiếng, không phải 3:00.
        assertEquals("ba giờ làm việc", MtInputNormalizer.normalizeForMt("ba giờ làm việc", Lang.VI))
    }

    @Test
    fun doesNotTreatVietnameseWindAsClock() {
        // "ba gió" = gió, không phải 3:00.
        assertEquals("ba gió", MtInputNormalizer.normalizeForMt("ba gió", Lang.VI))
    }

    @Test
    fun doesNotTreatEnglishMayModalAsMonth() {
        // "may second" = modal + ordinal, không phải May 2. (truecase: cap + period)
        assertEquals("I may second that.", MtInputNormalizer.normalizeForMt("i may second that", Lang.EN))
    }

    // --- New coverage (should convert) ---

    @Test
    fun normalizesVietnameseBareHourWithLucCue() {
        assertEquals("luc 3:00", MtInputNormalizer.normalizeForMt("luc ba gio", Lang.VI))
    }

    @Test
    fun normalizesVietnameseAfternoonToTwentyFourHour() {
        assertEquals("15:00", MtInputNormalizer.normalizeForMt("ba gio chieu", Lang.VI))
        assertEquals("19:00", MtInputNormalizer.normalizeForMt("bay gio toi", Lang.VI))
        assertEquals("7:00", MtInputNormalizer.normalizeForMt("bay gio sang", Lang.VI))
    }

    @Test
    fun normalizesEnglishMonthWithDatePrepOrYear() {
        assertEquals("On May 5.", MtInputNormalizer.normalizeForMt("on may fifth", Lang.EN))
        assertEquals("May 5, 2026.", MtInputNormalizer.normalizeForMt("may fifth twenty twenty six", Lang.EN))
    }

    @Test
    fun normalizesChineseTimeDatePercentCurrencyPhoneAndCardinalBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "我们定在六月五号下午两点半，折扣是百分之五十，价格是一百元，打电话给一三八一二三四五六七八并带上二十三个人",
            lang = Lang.ZH,
        )

        assertEquals(
            "我们定在6月5日下午2:30，折扣是50%，价格是100元，打电话给13812345678并带上23个人",
            normalized,
        )
    }

    @Test
    fun normalizesChineseVariousTimesBeforeMt() {
        assertEquals("3:15", MtInputNormalizer.normalizeForMt("三点一刻", Lang.ZH))
        assertEquals("10:30", MtInputNormalizer.normalizeForMt("十点半", Lang.ZH))
        assertEquals("4:00", MtInputNormalizer.normalizeForMt("四点整", Lang.ZH))
        assertEquals("14:20", MtInputNormalizer.normalizeForMt("十四点二十分", Lang.ZH))
    }

    @Test
    fun normalizesChineseDatesWithYearsBeforeMt() {
        assertEquals("2026年6月5日", MtInputNormalizer.normalizeForMt("二零二六年六月五号", Lang.ZH))
        assertEquals("2026年6月5日", MtInputNormalizer.normalizeForMt("二零二六年六月五日", Lang.ZH))
    }

    @Test
    fun normalizesChineseCurrencyDollarsBeforeMt() {
        assertEquals("$200", MtInputNormalizer.normalizeForMt("二百美元", Lang.ZH))
    }

    @Test
    fun normalizesRealUtf8ChineseBeforeMt() {
        val normalized = MtInputNormalizer.normalizeForMt(
            text = "\u6211\u4eec\u5b9a\u5728\u516d\u6708\u4e94\u53f7\u4e0b\u5348\u4e24\u70b9\u534a\uff0c\u6298\u6263\u662f\u767e\u5206\u4e4b\u4e94\u5341\uff0c\u4ef7\u683c\u662f\u4e00\u767e\u5143\uff0c\u6253\u7535\u8bdd\u7ed9\u4e00\u4e09\u516b\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u5e76\u5e26\u4e0a\u4e8c\u5341\u4e09\u4e2a\u4eba",
            lang = Lang.ZH,
        )

        assertEquals(
            "\u6211\u4eec\u5b9a\u57286\u67085\u65e5\u4e0b\u53482:30\uff0c\u6298\u6263\u662f50%\uff0c\u4ef7\u683c\u662f100\u5143\uff0c\u6253\u7535\u8bdd\u7ed913812345678\u5e76\u5e26\u4e0a23\u4e2a\u4eba",
            normalized,
        )
    }
}
