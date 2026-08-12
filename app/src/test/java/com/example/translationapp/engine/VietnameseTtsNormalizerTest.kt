package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class VietnameseTtsNormalizerTest {
    @Test
    fun normalizesDatesTimesCurrencyPercentUnitsAndPhonesForVietnameseTts() {
        val normalized = VietnameseTtsNormalizer.normalize(
            "Hôm nay là 25/12/2023, lúc 14:30. Giá 50.000đ, tăng 3-5%, tốc độ 120km/h, gọi 0912345678.",
        )

        assertEquals(
            "hôm nay là ngày hai mươi lăm tháng mười hai năm hai nghìn không trăm hai mươi ba, " +
                "lúc mười bốn giờ ba mươi phút. giá năm mươi nghìn đồng, tăng ba đến năm phần trăm, " +
                "tốc độ một trăm hai mươi ki-lô-mét trên giờ, gọi không chín một hai ba bốn năm sáu bảy tám.",
            normalized,
        )
    }

    @Test
    fun expandsUppercaseCodesAndAcronyms() {
        assertEquals(
            "tôi xem ti vi và đi tuyến ét ê ba",
            VietnameseTtsNormalizer.normalize("Tôi xem TV và đi tuyến SE3"),
        )
    }

    @Test
    fun leavesPlainVietnameseExceptCleanup() {
        assertEquals(
            "Xin chào mọi người.",
            VietnameseTtsNormalizer.normalize("  Xin   chào mọi người...  "),
        )
    }
}
