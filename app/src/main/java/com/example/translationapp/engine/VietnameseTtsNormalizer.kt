package com.example.translationapp.engine

import java.text.Normalizer
import java.util.Locale

/**
 * Lightweight Kotlin port of nghimestudio/vietnormalizer core preprocessing for VI TTS.
 * MIT upstream: https://github.com/nghimestudio/vietnormalizer
 *
 * ponytail: skips upstream 17K foreign-word CSV + broad transliteration; add them only if
 * VI TTS samples show foreign terms are the main pronunciation failure.
 */
object VietnameseTtsNormalizer {
    private val quickNeedle = Regex("https?://|www\\.|[\\d%\\$€¥₫@#&°]|[A-Z]{2,}")
    private val whitespace = Regex("""\s+""")
    private val thousandSep = Regex("""(\d{1,3}(?:\.\d{3})+)(?=\s|$|[^\d.,])""")
    private val decimal = Regex("""(\d+),(\d+)(?=\s|$|[^\d,])""")
    private val percentRange = Regex("""(\d+)\s*[-–—]\s*(\d+)\s*%""")
    private val percentDecimal = Regex("""(\d+),(\d+)\s*%""")
    private val percent = Regex("""(\d+)\s*%""")
    private val standaloneNumber = Regex("""\b\d+\b""")
    private val hmsTime = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val hhmmTime = Regex("""(\d{1,2})h(\d{2})(?![a-zà-ỹ])""", RegexOption.IGNORE_CASE)
    private val hTime = Regex("""(\d{1,2})h(?![a-zà-ỹ\d])""", RegexOption.IGNORE_CASE)
    private val gioPhutTime = Regex("""(\d+)\s*giờ\s*(\d+)\s*phút""")
    private val gioTime = Regex("""(\d+)\s*giờ(?!\s*\d)""")
    private val ngayRangeDate = Regex("""ngày\s+(\d{1,2})\s*[-–—]\s*(\d{1,2})\s*[/-]\s*(\d{1,2})(?:\s*[/-]\s*(\d{4}))?""")
    private val rangeDate = Regex("""(\d{1,2})\s*[-–—]\s*(\d{1,2})\s*[/-]\s*(\d{1,2})(?:\s*[/-]\s*(\d{4}))?""")
    private val monthRangeDate = Regex("""(\d{1,2})\s*[-–—]\s*(\d{1,2})\s*[/-]\s*(\d{4})""")
    private val sinhDate = Regex("""(Sinh|sinh)\s+ngày\s+(\d{1,2})[/-](\d{1,2})[/-](\d{4})""")
    private val fullDate = Regex("""(\d{1,2})[/-](\d{1,2})[/-](\d{4})""")
    private val monthYearDate = Regex("""(?:tháng\s+)?(\d{1,2})\s*[/-]\s*(\d{4})(?![/-]\d)""")
    private val dayMonthDate = Regex("""(\d{1,2})\s*[/-]\s*(\d{1,2})(?![/-]\d)(?!\d+\s*%)""")
    private val xThangYDate = Regex("""(\d+)\s*tháng\s*(\d+)""")
    private val thangXDate = Regex("""tháng\s*(\d+)""")
    private val ngayXDate = Regex("""ngày\s*(\d+)""")
    private val vndCurrency1 = Regex("""(\d+(?:,\d+)?)\s*(?:đồng|VND|vnđ)\b""", RegexOption.IGNORE_CASE)
    private val vndCurrency2 = Regex("""(\d+(?:,\d+)?)đ(?![a-zà-ỹ])""", RegexOption.IGNORE_CASE)
    private val usdCurrency1 = Regex("\\$\\s*(\\d+(?:,\\d+)?)")
    private val usdCurrency2 = Regex("(\\d+(?:,\\d+)?)\\s*(?:USD|\\$)", RegexOption.IGNORE_CASE)
    private val yearRange = Regex("""(\d{4})\s*[-–—]\s*(\d{4})""")
    private val ordinal = Regex("""(thứ|lần|bước|phần|chương|tập|số)\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val phoneVn = Regex("""\b0\d{9,10}\b""")
    private val phoneIntl = Regex("""\+84\d{9,10}\b""")
    private val roman = Regex("""\b([IVXLC]{2,})\b""")
    private val addressKeyword = Regex("""(số|nhà|đường|hẻm|ngõ|ngách|kiệt|phố)\s+(\d+(?:/\d+)+)""", RegexOption.IGNORE_CASE)
    private val address3Part = Regex("""\b(\d+)/(\d+)/(\d{1,3})\b""")
    private val addressBigNum = Regex("""\b(\d{3,})/(\d+)\b""")
    private val uppercaseCode = Regex("""\b([A-Z][A-Z0-9]+)\b""")
    private val url = Regex("""https?://\S+|www\.\S+""")
    private val email = Regex("""\S+@\S+\.\S+""")
    private val repeatedPunctuation = Regex("""([!?.]){2,}""")
    private val cleanChars = Regex("[\\\\()¯\"“”]")
    private val nonNumberDash = Regex("""(?<!\d)-(?!\d)""")
    private val unsupportedChars = Regex("""[^\u0000-\u024F\u1E00-\u1EFF]""")

    private val digits = mapOf(
        '0' to "không", '1' to "một", '2' to "hai", '3' to "ba", '4' to "bốn",
        '5' to "năm", '6' to "sáu", '7' to "bảy", '8' to "tám", '9' to "chín",
    )
    private val teens = mapOf(
        10 to "mười", 11 to "mười một", 12 to "mười hai", 13 to "mười ba",
        14 to "mười bốn", 15 to "mười lăm", 16 to "mười sáu", 17 to "mười bảy",
        18 to "mười tám", 19 to "mười chín",
    )
    private val tens = mapOf(
        2 to "hai mươi", 3 to "ba mươi", 4 to "bốn mươi", 5 to "năm mươi",
        6 to "sáu mươi", 7 to "bảy mươi", 8 to "tám mươi", 9 to "chín mươi",
    )
    private val ordinals = mapOf(
        "1" to "nhất", "2" to "hai", "3" to "ba", "4" to "tư", "5" to "năm",
        "6" to "sáu", "7" to "bảy", "8" to "tám", "9" to "chín", "10" to "mười",
    )
    private val letterNames = mapOf(
        'A' to "a", 'B' to "bê", 'C' to "xê", 'D' to "đê", 'E' to "ê",
        'F' to "ép", 'G' to "giê", 'H' to "hát", 'I' to "i", 'J' to "giây",
        'K' to "ca", 'L' to "e-lờ", 'M' to "em", 'N' to "en", 'O' to "o",
        'P' to "pê", 'Q' to "cu", 'R' to "e-rờ", 'S' to "ét", 'T' to "tê",
        'U' to "u", 'V' to "vê", 'W' to "vê kép", 'X' to "ích", 'Y' to "i",
        'Z' to "dét",
    )
    private val acronymMap = mapOf(
        "ai" to "trí tuệ nhân tạo",
        "tv" to "ti vi",
    )
    private val unitMap = linkedMapOf(
        "km/h" to "ki-lô-mét trên giờ", "cm/s" to "xăng-ti-mét trên giây",
        "mm/h" to "mi-li-mét trên giờ", "m/s" to "mét trên giây",
        "km²" to "ki-lô-mét vuông", "km2" to "ki-lô-mét vuông",
        "cm²" to "xăng-ti-mét vuông", "cm2" to "xăng-ti-mét vuông",
        "m²" to "mét vuông", "m2" to "mét vuông",
        "km³" to "ki-lô-mét khối", "km3" to "ki-lô-mét khối",
        "cm³" to "xăng-ti-mét khối", "cm3" to "xăng-ti-mét khối",
        "m³" to "mét khối", "m3" to "mét khối",
        "inch" to "in", "dam" to "đề-ca-mét", "sec" to "giây",
        "hrs" to "giờ", "min" to "phút", "kmh" to "ki-lô-mét trên giờ",
        "cm" to "xăng-ti-mét", "mm" to "mi-li-mét", "km" to "ki-lô-mét",
        "dm" to "đề-xi-mét", "hm" to "héc-tô-mét", "kg" to "ki-lô-gam",
        "mg" to "mi-li-gam", "ml" to "mi-li-lít", "ha" to "héc-ta",
        "hr" to "giờ", "ms" to "mét trên giây", "°C" to "độ C",
        "°F" to "độ F", "°K" to "độ K", "m" to "mét", "g" to "gam",
        "t" to "tấn", "l" to "lít", "s" to "giây",
    )
    private val unitPatterns = unitMap.map { (unit, _) ->
        val escaped = Regex.escape(unit)
        if (unit.length == 1) {
            unit to Regex("""(\d+)\s*$escaped(?!\s*[a-zA-Zà-ỹ])(?=\s*[^a-zA-Zà-ỹ]|$)""", RegexOption.IGNORE_CASE)
        } else {
            unit to Regex("""(\d+)\s*$escaped(?=\s|[^\w]|$)""", RegexOption.IGNORE_CASE)
        }
    }

    fun normalize(text: String): String {
        if (text.isBlank()) return text
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
        if (!quickNeedle.containsMatchIn(nfc)) return cleanupOnly(nfc)

        var out = removeSpecialChars(nfc)
        out = normalizePunctuation(out)
        out = cleanText(out)
        out = convertAddressNumber(out)
        out = yearRange.replace(out) { "${numberToWords(it.groupValues[1])} đến ${numberToWords(it.groupValues[2])}" }
        out = percentRange.replace(out) { "${numberToWords(it.groupValues[1])} đến ${numberToWords(it.groupValues[2])} phần trăm" }
        out = convertDate(out)
        out = convertTime(out)
        out = ordinal.replace(out) {
            "${it.groupValues[1]} ${ordinals[it.groupValues[2]] ?: numberToWords(it.groupValues[2])}"
        }
        out = thousandSep.replace(out) { it.value.replace(".", "") }
        out = convertCurrency(out)
        out = convertPercentage(out)
        out = convertPhoneNumber(out)
        out = decimal.replace(out) {
            "${numberToWords(it.groupValues[1])} phẩy ${numberToWords(it.groupValues[2].trimStart('0').ifEmpty { "0" })}"
        }
        out = convertMeasurementUnits(out)
        out = roman.replace(out) {
            romanToInt(it.groupValues[1]).takeIf { value -> value in 1..99 }?.let { value -> numberToWords(value.toString()) }
                ?: it.value
        }
        out = standaloneNumber.replace(out) { numberToWords(it.value) }
        out = uppercaseCode.replace(out, ::replaceUppercaseCode)
        return cleanupOnly(out.lowercase(Locale.ROOT))
    }

    private fun cleanupOnly(text: String): String =
        whitespace.replace(normalizePunctuation(text).trim(), " ")

    private fun removeSpecialChars(text: String): String =
        email.replace(
            url.replace(
                text.replace("&", " và ")
                    .replace("@", " a còng ")
                    .replace("#", " thăng ")
                    .replace("*", "")
                    .replace("_", " ")
                    .replace("~", "")
                    .replace("`", "")
                    .replace("^", ""),
                "",
            ),
            "",
        )

    private fun normalizePunctuation(text: String): String =
        repeatedPunctuation.replace(
            text.replace(Regex("""["“”„‟]"""), "\"")
                .replace(Regex("""['‘’‚‛]"""), "'")
                .replace(Regex("""[–—−]"""), "-")
                .replace(Regex("""\.{3,}"""), "...")
                .replace("…", "..."),
        ) { it.value.first().toString() }

    private fun cleanText(text: String): String =
        unsupportedChars.replace(
            nonNumberDash.replace(
                text.replace(Regex("""\s—"""), ".").replace(Regex("""\b_\b"""), " ").replace(cleanChars, " "),
                " ",
            ),
            "",
        ).trim()

    private fun convertCurrency(text: String): String {
        var out = vndCurrency1.replace(text) { "${numberToWords(it.groupValues[1].replace(",", ""))} đồng" }
        out = vndCurrency2.replace(out) { "${numberToWords(it.groupValues[1].replace(",", ""))} đồng" }
        out = usdCurrency1.replace(out) { "${numberToWords(it.groupValues[1].replace(",", ""))} đô la" }
        return usdCurrency2.replace(out) { "${numberToWords(it.groupValues[1].replace(",", ""))} đô la" }
    }

    private fun convertPercentage(text: String): String {
        var out = percentDecimal.replace(text) {
            "${numberToWords(it.groupValues[1])} phẩy ${numberToWords(it.groupValues[2].trimStart('0').ifEmpty { "0" })} phần trăm"
        }
        return percent.replace(out) { "${numberToWords(it.groupValues[1])} phần trăm" }
    }

    private fun convertTime(text: String): String {
        var out = hmsTime.replace(text) {
            buildString {
                append(numberToWords(it.groupValues[1])).append(" giờ")
                append(' ').append(numberToWords(it.groupValues[2])).append(" phút")
                if (it.groupValues[3].isNotEmpty()) append(' ').append(numberToWords(it.groupValues[3])).append(" giây")
            }
        }
        out = hhmmTime.replace(out) {
            val h = it.groupValues[1].toInt()
            val m = it.groupValues[2].toInt()
            if (h in 0..23 && m in 0..59) "${numberToWords(it.groupValues[1])} giờ ${numberToWords(it.groupValues[2])}" else it.value
        }
        out = hTime.replace(out) {
            val h = it.groupValues[1].toInt()
            if (h in 0..23) "${numberToWords(it.groupValues[1])} giờ" else it.value
        }
        out = gioPhutTime.replace(out) { "${numberToWords(it.groupValues[1])} giờ ${numberToWords(it.groupValues[2])} phút" }
        return gioTime.replace(out) { "${numberToWords(it.groupValues[1])} giờ" }
    }

    private fun convertDate(text: String): String {
        var out = ngayRangeDate.replace(text) {
            val d1 = it.groupValues[1]
            val d2 = it.groupValues[2]
            val m = it.groupValues[3]
            val y = it.groupValues[4].ifEmpty { null }
            if (validDate(d1, m, y) && validDate(d2, m, y)) {
                "ngày ${numberToWords(d1)} đến ${numberToWords(d2)} tháng ${numberToWords(m)}" +
                    (y?.let { year -> " năm ${numberToWords(year)}" } ?: "")
            } else it.value
        }
        out = rangeDate.replace(out) {
            val d1 = it.groupValues[1]
            val d2 = it.groupValues[2]
            val m = it.groupValues[3]
            val y = it.groupValues[4].ifEmpty { null }
            if (validDate(d1, m, y) && validDate(d2, m, y)) {
                "${numberToWords(d1)} đến ${numberToWords(d2)} tháng ${numberToWords(m)}" +
                    (y?.let { year -> " năm ${numberToWords(year)}" } ?: "")
            } else it.value
        }
        out = monthRangeDate.replace(out) {
            val m1 = it.groupValues[1]
            val m2 = it.groupValues[2]
            val y = it.groupValues[3]
            if (validMonth(m1) && validMonth(m2) && y.toInt() in 1000..9999) {
                "tháng ${numberToWords(m1)} đến tháng ${numberToWords(m2)} năm ${numberToWords(y)}"
            } else it.value
        }
        out = sinhDate.replace(out) {
            if (validDate(it.groupValues[2], it.groupValues[3], it.groupValues[4])) {
                "${it.groupValues[1]} ngày ${numberToWords(it.groupValues[2])} tháng ${numberToWords(it.groupValues[3])} năm ${numberToWords(it.groupValues[4])}"
            } else it.value
        }
        out = fullDate.replace(out) {
            if (validDate(it.groupValues[1], it.groupValues[2], it.groupValues[3])) {
                "ngày ${numberToWords(it.groupValues[1])} tháng ${numberToWords(it.groupValues[2])} năm ${numberToWords(it.groupValues[3])}"
            } else it.value
        }
        out = monthYearDate.replace(out) {
            if (validMonth(it.groupValues[1]) && it.groupValues[2].toInt() in 1000..9999) {
                "tháng ${numberToWords(it.groupValues[1])} năm ${numberToWords(it.groupValues[2])}"
            } else it.value
        }
        out = dayMonthDate.replace(out) {
            if (validDate(it.groupValues[1], it.groupValues[2], null)) {
                "${numberToWords(it.groupValues[1])} tháng ${numberToWords(it.groupValues[2])}"
            } else it.value
        }
        out = xThangYDate.replace(out) {
            if (validDate(it.groupValues[1], it.groupValues[2], null)) {
                "ngày ${numberToWords(it.groupValues[1])} tháng ${numberToWords(it.groupValues[2])}"
            } else it.value
        }
        out = thangXDate.replace(out) {
            if (validMonth(it.groupValues[1])) "tháng ${numberToWords(it.groupValues[1])}" else it.value
        }
        return ngayXDate.replace(out) {
            val day = it.groupValues[1].toInt()
            if (day in 1..31) "ngày ${numberToWords(it.groupValues[1])}" else it.value
        }
    }

    private fun convertPhoneNumber(text: String): String {
        fun spell(s: String) = s.filter(Char::isDigit).map { digits.getValue(it) }.joinToString(" ")
        return phoneIntl.replace(phoneVn.replace(text) { spell(it.value) }) { spell(it.value) }
    }

    private fun convertMeasurementUnits(text: String): String {
        var out = text
        for ((unit, pattern) in unitPatterns) {
            out = pattern.replace(out) { "${it.groupValues[1]} ${unitMap.getValue(unit)}" }
        }
        return out
    }

    private fun convertAddressNumber(text: String): String {
        fun readParts(value: String) = value.split('/').joinToString(" trên ") { numberToWords(it) }
        var out = addressKeyword.replace(text) { "${it.groupValues[1]} ${readParts(it.groupValues[2])}" }
        out = address3Part.replace(out) { readParts("${it.groupValues[1]}/${it.groupValues[2]}/${it.groupValues[3]}") }
        return addressBigNum.replace(out) { readParts("${it.groupValues[1]}/${it.groupValues[2]}") }
    }

    private fun replaceUppercaseCode(match: MatchResult): String {
        val code = match.groupValues[1]
        acronymMap[code.lowercase(Locale.ROOT)]?.let { return it }
        val parts = ArrayList<String>()
        var i = 0
        while (i < code.length) {
            val ch = code[i]
            if (ch.isDigit()) {
                var j = i + 1
                while (j < code.length && code[j].isDigit()) j++
                parts.add(numberToWords(code.substring(i, j)))
                i = j
            } else {
                letterNames[ch.uppercaseChar()]?.let(parts::add)
                i++
            }
        }
        return parts.joinToString(" ")
    }

    private fun numberToWords(raw: String): String {
        var s = raw.trim()
        val negative = s.startsWith("-")
        if (negative) s = s.drop(1)
        s = s.trimStart('0').ifEmpty { "0" }
        val n = s.toLongOrNull() ?: return raw
        val words = when {
            n == 0L -> "không"
            n < 10 -> digits.getValue(s.single())
            n < 20 -> teens.getValue(n.toInt())
            n < 100 -> twoDigits(n.toInt())
            n < 1_000 -> groupToWords(n.toInt())
            n < 1_000_000 -> largeToWords(n, 1_000, "nghìn")
            n < 1_000_000_000 -> largeToWords(n, 1_000_000, "triệu")
            n < 1_000_000_000_000 -> largeToWords(n, 1_000_000_000, "tỷ")
            else -> s.map { digits[it] ?: it.toString() }.joinToString(" ")
        }
        return if (negative) "âm $words" else words
    }

    private fun twoDigits(n: Int): String {
        val ten = n / 10
        val one = n % 10
        if (one == 0) return tens.getValue(ten)
        val suffix = when (one) {
            1 -> "mốt"
            4 -> "tư"
            5 -> "lăm"
            else -> digits.getValue(one.digitToChar())
        }
        return "${tens.getValue(ten)} $suffix"
    }

    private fun groupToWords(n: Int): String {
        if (n < 100) return numberToWords(n.toString())
        val hundreds = n / 100
        val rest = n % 100
        val prefix = "${digits.getValue(hundreds.digitToChar())} trăm"
        return when {
            rest == 0 -> prefix
            rest < 10 -> "$prefix lẻ ${digits.getValue(rest.digitToChar())}"
            else -> "$prefix ${numberToWords(rest.toString())}"
        }
    }

    private fun largeToWords(n: Long, scale: Long, label: String): String {
        val high = n / scale
        val rest = (n % scale).toInt()
        val prefix = "${numberToWords(high.toString())} $label"
        return when {
            rest == 0 -> prefix
            rest < 10 -> "$prefix không trăm lẻ ${digits.getValue(rest.digitToChar())}"
            rest < 100 -> "$prefix không trăm ${numberToWords(rest.toString())}"
            else -> "$prefix ${numberToWords(rest.toString())}"
        }
    }

    private fun validMonth(month: String): Boolean = month.toIntOrNull()?.let { it in 1..12 } == true

    private fun validDate(day: String, month: String, year: String?): Boolean {
        val d = day.toIntOrNull() ?: return false
        val m = month.toIntOrNull() ?: return false
        val y = year?.toIntOrNull()
        return d in 1..31 && m in 1..12 && (y == null || y in 1000..9999)
    }

    private fun romanToInt(s: String): Int {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100)
        var total = 0
        var prev = 0
        for (ch in s.reversed()) {
            val value = values[ch] ?: return -1
            if (value < prev) total -= value else total += value
            prev = value
        }
        return total
    }
}
