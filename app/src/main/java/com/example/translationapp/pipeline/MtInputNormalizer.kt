package com.example.translationapp.pipeline

import com.example.translationapp.engine.Lang
import java.text.Normalizer
import java.util.Locale

object MtInputNormalizer {
    private val wordRegex = Regex("\\p{L}+|\\d+")

    private val monthNames = listOf(
        "",
        "January",
        "February",
        "March",
        "April",
        "May",
        "June",
        "July",
        "August",
        "September",
        "October",
        "November",
        "December",
    )

    private val viDigits = mapOf(
        "khong" to 0,
        "mot" to 1,
        "hai" to 2,
        "ba" to 3,
        "bon" to 4,
        "tu" to 4,
        "nam" to 5,
        "lam" to 5,
        "sau" to 6,
        "bay" to 7,
        "tam" to 8,
        "chin" to 9,
    )

    private val enDigits = mapOf(
        "zero" to 0,
        "oh" to 0,
        "one" to 1,
        "two" to 2,
        "three" to 3,
        "four" to 4,
        "five" to 5,
        "six" to 6,
        "seven" to 7,
        "eight" to 8,
        "nine" to 9,
    )

    private val enSmallNumbers = enDigits + mapOf(
        "ten" to 10,
        "eleven" to 11,
        "twelve" to 12,
        "thirteen" to 13,
        "fourteen" to 14,
        "fifteen" to 15,
        "sixteen" to 16,
        "seventeen" to 17,
        "eighteen" to 18,
        "nineteen" to 19,
    )

    private val enTens = mapOf(
        "twenty" to 20,
        "thirty" to 30,
        "forty" to 40,
        "fifty" to 50,
        "sixty" to 60,
        "seventy" to 70,
        "eighty" to 80,
        "ninety" to 90,
    )

    private val enOrdinals = mapOf(
        "first" to 1,
        "second" to 2,
        "third" to 3,
        "fourth" to 4,
        "fifth" to 5,
        "sixth" to 6,
        "seventh" to 7,
        "eighth" to 8,
        "ninth" to 9,
        "tenth" to 10,
        "eleventh" to 11,
        "twelfth" to 12,
        "thirteenth" to 13,
        "fourteenth" to 14,
        "fifteenth" to 15,
        "sixteenth" to 16,
        "seventeenth" to 17,
        "eighteenth" to 18,
        "nineteenth" to 19,
        "twentieth" to 20,
        "twentyfirst" to 21,
        "twentysecond" to 22,
        "twentythird" to 23,
        "twentyfourth" to 24,
        "twentyfifth" to 25,
        "twentysixth" to 26,
        "twentyseventh" to 27,
        "twentyeighth" to 28,
        "twentyninth" to 29,
        "thirtieth" to 30,
        "thirtyfirst" to 31,
    )

    private val enMonths = mapOf(
        "january" to "January",
        "february" to "February",
        "march" to "March",
        "april" to "April",
        "may" to "May",
        "june" to "June",
        "july" to "July",
        "august" to "August",
        "september" to "September",
        "october" to "October",
        "november" to "November",
        "december" to "December",
    )

    private val enSafeCardinalFollowers = setOf(
        "people",
        "person",
        "times",
        "minutes",
        "seconds",
        "days",
        "weeks",
        "months",
        "years",
        "items",
        "files",
        "tickets",
    )

    private val viSafeCardinalFollowers = setOf(
        "nguoi",
        "lan",
        "phut",
        "giay",
        "ngay",
        "tuan",
        "thang",
        "nam",
        "cai",
        "tep",
        "file",
    )

    // "gio" mất dấu = giờ(hour) | gió(wind) | giở(open). Chỉ giờ mới là clock.
    // Dùng raw (còn dấu) để loại gió/giở. "gio" trần (không dấu) vẫn cho qua (best-effort ASR).
    private val viGioNonClock = setOf("gió", "giở", "giỏ")

    // "dong" mất dấu = đồng(VND) | dòng(line) | đông(crowd/winter/east) | động(move/cave/verb).
    // Chỉ đồng (+ "dong" trần) mới là tiền; loại các raw còn lại.
    private val viDongNonMoney = setOf("dòng", "đông", "động", "dồng")
    // đồng + {ý, hồ, bào, nghiệp, phục} = không phải tiền (đồng ý, đồng hồ...).
    private val viDongNonMoneyNext = setOf("y", "ho", "bao", "nghiep", "phuc", "huong", "bang", "loat")

    // Số tiền VND nói thực tế >= 1000 (mệnh giá nhỏ nhất lưu hành). Chặn "hai dòng"->2, "đồng ý".
    private const val VI_MONEY_MIN = 1000

    // Cue báo đây là giờ đồng hồ (không phải khoảng thời lượng). Đứng trước số giờ.
    private val viClockCueBefore = setOf("luc", "vao", "khoang", "tam", "chung")

    // Buổi đứng sau "<n> giờ" -> suy ra 24h. chieu/toi/dem +12 (khi giờ 1..11).
    private val viDayParts = setOf("sang", "trua", "chieu", "toi", "dem")

    // Tháng tiếng Anh trùng từ thường: may(modal) | march(verb) | august(adj).
    // Chỉ coi là tháng khi có giới từ ngày đứng trước HOẶC có năm theo sau.
    private val enAmbiguousMonths = setOf("may", "march", "august")
    private val enDatePreps = setOf(
        "in", "on", "by", "since", "until", "til", "till", "through",
        "of", "this", "next", "last", "early", "late", "mid",
    )

    fun normalizeForMt(text: String, lang: Lang): String {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return text
        val replacements = when (lang) {
            Lang.VI -> vietnameseReplacements(tokens)
            Lang.EN -> englishReplacements(tokens)
            Lang.ZH -> chineseReplacements(text)
        }
        val applied = applyReplacements(text, replacements)
        // EN nguồn từ ASR là chữ thường, không dấu câu. Base opus-mt-en-vi/en-zh được train trên
        // text có hoa + dấu câu nên dịch rất tệ khi thiếu (vd "hello" -> "Có thể"). Truecase + thêm
        // dấu kết câu cứu chất lượng (vd "hello" -> "Xin chào."). Idempotent với text đã chuẩn (pivot MT).
        return if (lang == Lang.EN) truecaseForMt(applied) else applied
    }

    /** Viết hoa chữ cái đầu + đảm bảo có dấu kết câu. An toàn khi text đã đúng (không đổi). */
    private fun truecaseForMt(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return text
        val firstAlpha = trimmed.indexOfFirst { it.isLetter() }
        val cased = if (firstAlpha >= 0 && trimmed[firstAlpha].isLowerCase()) {
            trimmed.substring(0, firstAlpha) + trimmed[firstAlpha].uppercaseChar() + trimmed.substring(firstAlpha + 1)
        } else {
            trimmed
        }
        return if (cased.lastOrNull() in setOf('.', '!', '?', '。', '！', '？')) cased else "$cased."
    }

    private fun vietnameseReplacements(tokens: List<Token>): List<Replacement> {
        val replacements = mutableListOf<Replacement>()
        val used = mutableSetOf<Int>()
    collectVietnameseTimes(tokens, replacements, used)
    collectVietnameseDates(tokens, replacements, used)
    collectVietnameseMonthDayDates(tokens, replacements, used)
    collectVietnamesePercentages(tokens, replacements, used)
        collectVietnameseMoney(tokens, replacements, used)
        collectDigitSequences(tokens, viDigits, minLength = 7, replacements, used)
        collectVietnameseSafeCardinals(tokens, replacements, used)
        return replacements
    }

    private fun englishReplacements(tokens: List<Token>): List<Replacement> {
        val replacements = mutableListOf<Replacement>()
        val used = mutableSetOf<Int>()
        collectEnglishTimes(tokens, replacements, used)
        collectEnglishDates(tokens, replacements, used)
        collectEnglishPercentages(tokens, replacements, used)
        collectEnglishMoney(tokens, replacements, used)
        collectDigitSequences(tokens, enDigits, minLength = 7, replacements, used)
        collectEnglishSafeCardinals(tokens, replacements, used)
        return replacements
    }

    private fun chineseReplacements(text: String): List<Replacement> {
        val replacements = mutableListOf<Replacement>()
        val used = mutableSetOf<Int>()

        // 1. Date: (Y年)?M月D号/日
        val dateRegex = Regex("(?:([零一二三四五六七八九]+)年)?([一二三四五六七八九十]+)月([一二三四五六七八九十]+)[号日]")
        dateRegex.findAll(text).forEach { match ->
            val range = match.range
            if (range.none { it in used }) {
                val yearStr = match.groups[1]?.value
                val monthStr = match.groups[2]?.value ?: ""
                val dayStr = match.groups[3]?.value ?: ""
                val yearVal = yearStr?.let { parseZhNumber(it) }
                val monthVal = parseZhNumber(monthStr)
                val dayVal = parseZhNumber(dayStr)
                if (monthVal != null && monthVal in 1..12 && dayVal != null && dayVal in 1..31) {
                    val formatted = if (yearVal != null) "${yearVal}年${monthVal}月${dayVal}日" else "${monthVal}月${dayVal}日"
                    replacements.add(Replacement(range.first, range.last, formatted))
                    used.addAll(range)
                }
            }
        }

        // 2. Time: H点(半/一刻/三刻/整/M分)
        val timeRegex = Regex("([一二两三四五六七八九十]+)点(半|一刻|三刻|整|([一二三四五六七八九十]+)分)?")
        timeRegex.findAll(text).forEach { match ->
            val range = match.range
            if (range.none { it in used }) {
                val hourStr = match.groups[1]?.value ?: ""
                val minStr = match.groups[2]?.value
                val minDigitsStr = match.groups[3]?.value
                val hourVal = parseZhNumber(hourStr)
                if (hourVal != null && hourVal in 0..23) {
                    val minVal = when {
                        minStr == "半" -> 30
                        minStr == "一刻" -> 15
                        minStr == "三刻" -> 45
                        minStr == "整" || minStr == null -> 0
                        minDigitsStr != null -> parseZhNumber(minDigitsStr) ?: 0
                        else -> 0
                    }
                    if (minVal in 0..59) {
                        replacements.add(Replacement(range.first, range.last, "$hourVal:${minVal.toString().padStart(2, '0')}"))
                        used.addAll(range)
                    }
                }
            }
        }

        // 3. Percentage: 百分之N
        val percentRegex = Regex("百分之([一二两三四五六七八九十百]+)")
        percentRegex.findAll(text).forEach { match ->
            val range = match.range
            if (range.none { it in used }) {
                val numStr = match.groups[1]?.value ?: ""
                val numVal = parseZhNumber(numStr)
                if (numVal != null && numVal in 0..100) {
                    replacements.add(Replacement(range.first, range.last, "$numVal%"))
                    used.addAll(range)
                }
            }
        }

        // 4. Currency: N元/块/角/美元
        val currencyRegex = Regex("([一二两三四五六七八九十百千万亿]+)(元|块|角|美元|港币|人民币)")
        currencyRegex.findAll(text).forEach { match ->
            val range = match.range
            if (range.none { it in used }) {
                val numStr = match.groups[1]?.value ?: ""
                val unitStr = match.groups[2]?.value ?: ""
                val numVal = parseZhNumber(numStr)
                if (numVal != null) {
                    val formatted = when (unitStr) {
                        "美元" -> "$$numVal"
                        "元", "块", "人民币" -> "${numVal}元"
                        "角" -> "${numVal}角"
                        "港币" -> "${numVal}港币"
                        else -> "${numVal}${unitStr}"
                    }
                    replacements.add(Replacement(range.first, range.last, formatted))
                    used.addAll(range)
                }
            }
        }

        // 5. Safe Cardinals: N个/人/次...
        val cardinalRegex = Regex("([一二两三四五六七八九十百千万亿]+)(个|人|次|天|分钟|秒|岁|只|本|张|家|倍)")
        cardinalRegex.findAll(text).forEach { match ->
            val range = match.range
            if (range.none { it in used }) {
                val numStr = match.groups[1]?.value ?: ""
                val unitStr = match.groups[2]?.value ?: ""
                val numVal = parseZhNumber(numStr)
                if (numVal != null) {
                    replacements.add(Replacement(range.first, range.last, "$numVal$unitStr"))
                    used.addAll(range)
                }
            }
        }

        // 6. Phone / Digit Sequences: consecutive 7+ digits
        val phoneRegex = Regex("[零一二三四五六七八九]{7,}")
        val digitMap = mapOf(
            '零' to '0', '一' to '1', '二' to '2', '两' to '2', '三' to '3', '四' to '4',
            '五' to '5', '六' to '6', '七' to '7', '八' to '8', '九' to '9'
        )
        phoneRegex.findAll(text).forEach { match ->
            val range = match.range
            if (range.none { it in used }) {
                val digits = match.value.map { digitMap[it] ?: it }.joinToString("")
                replacements.add(Replacement(range.first, range.last, digits))
                used.addAll(range)
            }
        }

        return replacements
    }

    private fun parseZhNumber(s: String): Int? {
        val digitMap = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
        )
        if (s.isEmpty()) return null
        if (s.all { it in digitMap }) {
            return s.map { digitMap[it] }.joinToString("").toIntOrNull()
        }

        var result = 0
        var section = 0
        var number = 0
        var hasThousandOrHundredOrTen = false

        for (char in s) {
            val digit = digitMap[char]
            if (digit != null) {
                number = digit
            } else {
                when (char) {
                    '十' -> {
                        if (number == 0 && !hasThousandOrHundredOrTen) number = 1
                        section += number * 10
                        number = 0
                        hasThousandOrHundredOrTen = true
                    }
                    '百' -> {
                        if (number == 0) number = 1
                        section += number * 100
                        number = 0
                        hasThousandOrHundredOrTen = true
                    }
                    '千' -> {
                        if (number == 0) number = 1
                        section += number * 1000
                        number = 0
                        hasThousandOrHundredOrTen = true
                    }
                    '万' -> {
                        section += number
                        result += (section.takeIf { it > 0 } ?: 1) * 10000
                        section = 0
                        number = 0
                        hasThousandOrHundredOrTen = false
                    }
                    '亿' -> {
                        section += number
                        result += (section.takeIf { it > 0 } ?: 1) * 100000000
                        section = 0
                        number = 0
                        hasThousandOrHundredOrTen = false
                    }
                    else -> return null
                }
            }
        }
        return result + section + number
    }

    private fun collectVietnameseTimes(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in tokens.indices) {
            if (tokens[index].normalized != "gio" || index in used) continue
            // "gio" còn dấu là gió/giở -> không phải giờ đồng hồ.
            if (tokens[index].raw in viGioNonClock) continue
            val hour = findNumberBefore(tokens, index, maxWords = 4, range = 0..23, ::parseViNumber, used) ?: continue
            val minuteStart = index + 1
            val half = tokens.getOrNull(minuteStart)?.normalized == "ruoi"
            val less = tokens.getOrNull(minuteStart)?.normalized == "kem"
            val minute = when {
                half -> NumberMatch(minuteStart, minuteStart, 30)
                less -> findNumberAfter(tokens, minuteStart + 1, maxWords = 4, range = 1..59, ::parseViNumber, used)
                else -> {
                    val m = findNumberAfter(tokens, minuteStart, maxWords = 4, range = 0..59, ::parseViNumber, used)
                    // Phút đơn-token (năm, lăm, mười...) trùng từ thường (làm, nằm, nam...).
                    // "ba giờ làm việc" -> lam=5 sai. Chỉ nhận phút đơn-token khi có "phút" theo sau.
                    if (m != null && m.startIndex == m.endIndex &&
                        tokens.getOrNull(m.endIndex + 1)?.normalized != "phut"
                    ) {
                        null
                    } else {
                        m
                    }
                }
            }
            var endIndex = minute?.endIndex ?: index
            if (minute != null && tokens.getOrNull(endIndex + 1)?.normalized == "phut") {
                endIndex += 1
            }
            // Buổi đứng ngay sau cụm giờ -> cue + suy ra 24h.
            val dayPartIndex = endIndex + 1
            val dayPart = tokens.getOrNull(dayPartIndex)?.normalized?.takeIf { it in viDayParts }
            if (dayPart != null) endIndex = dayPartIndex
            // Cue giờ-đồng-hồ đứng trước số giờ (lúc/vào/khoảng/tầm).
            val cueBefore = (1..2).any { back ->
                tokens.getOrNull(hour.startIndex - back)?.normalized in viClockCueBefore
            }
            // Không có cue nào (phút/buổi/giới-từ) => mơ hồ với thời lượng ("ba giờ làm")
            // và "bây giờ"/"bảy giờ" trần. Bỏ qua, để nguyên chữ.
            if (minute == null && dayPart == null && !cueBefore) continue
            var hourValue = if (less && minute != null) Math.floorMod(hour.value - 1, 24) else hour.value
            val minuteValue = if (less && minute != null) 60 - minute.value else minute?.value ?: 0
            // chiều/tối/đêm -> +12 khi giờ 1..11; sáng/trưa giữ nguyên.
            if (dayPart in setOf("chieu", "toi", "dem") && hourValue in 1..11) hourValue += 12
            addReplacement(tokens, hour.startIndex, endIndex, "$hourValue:${minuteValue.toString().padStart(2, '0')}", replacements, used)
        }
    }

    private fun collectVietnameseDates(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        var index = 0
        while (index < tokens.size) {
            if (tokens[index].normalized != "ngay" || index in used) {
                index += 1
                continue
            }
            val day = findNumberAfter(tokens, index + 1, maxWords = 4, range = 1..31, ::parseViNumber, used)
            if (day == null) {
                index += 1
                continue
            }
            val monthMarker = day.endIndex + 1
            if (tokens.getOrNull(monthMarker)?.normalized != "thang") {
                index += 1
                continue
            }
            val month = findNumberAfter(tokens, monthMarker + 1, maxWords = 3, range = 1..12, ::parseViNumber, used)
            if (month == null) {
                index += 1
                continue
            }
            var endIndex = month.endIndex
            var text = "${monthNames[month.value]} ${day.value}"
            val yearMarker = month.endIndex + 1
            if (tokens.getOrNull(yearMarker)?.normalized == "nam") {
                val year = findNumberAfter(tokens, yearMarker + 1, maxWords = 7, range = 1900..2100, ::parseViYear, used)
                if (year != null) {
                    endIndex = year.endIndex
                    text += ", ${year.value}"
                }
            }
            addReplacement(tokens, index, endIndex, text, replacements, used)
            index = endIndex + 1
    }
}

private fun collectVietnameseMonthDayDates(
    tokens: List<Token>,
    replacements: MutableList<Replacement>,
    used: MutableSet<Int>,
) {
    var index = 0
    while (index < tokens.size) {
        if (tokens[index].normalized != "thang" || index in used) {
            index += 1
            continue
        }

        val month = findNumberAfter(tokens, index + 1, maxWords = 3, range = 1..12, ::parseViNumber, used)
        if (month == null) {
            index += 1
            continue
        }
        val dayMarker = month.endIndex + 1
        if (tokens.getOrNull(dayMarker)?.normalized != "ngay" || dayMarker in used) {
            index += 1
            continue
        }
        val day = findNumberAfter(tokens, dayMarker + 1, maxWords = 4, range = 1..31, ::parseViNumber, used)
        if (day == null) {
            index += 1
            continue
        }

        var endIndex = day.endIndex
        var text = "${monthNames[month.value]} ${day.value}"
        val yearMarker = day.endIndex + 1
        if (tokens.getOrNull(yearMarker)?.normalized == "nam" && yearMarker !in used) {
            val year = findNumberAfter(tokens, yearMarker + 1, maxWords = 7, range = 1900..2100, ::parseViYear, used)
            if (year != null) {
                endIndex = year.endIndex
                text += ", ${year.value}"
            }
        }
        addReplacement(tokens, index, endIndex, text, replacements, used)
        index = endIndex + 1
    }
}

private fun collectVietnamesePercentages(
    tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in 1 until tokens.size) {
            if (tokens[index].normalized != "tram" || tokens.getOrNull(index - 1)?.normalized != "phan") continue
            val number = findNumberBefore(tokens, index - 1, maxWords = 5, range = 0..100, ::parseViNumber, used) ?: continue
            addReplacement(tokens, number.startIndex, index, "${number.value}%", replacements, used)
        }
    }

    private fun collectVietnameseMoney(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in tokens.indices) {
            when (tokens[index].normalized) {
                "dong", "vnd" -> {
                    val isVnd = tokens[index].normalized == "vnd"
                    if (!isVnd) {
                        // "dong" còn dấu là dòng/đông/động -> không phải tiền.
                        if (tokens[index].raw in viDongNonMoney) continue
                        // đồng + {ý, hồ, bào...} -> đồng ý / đồng hồ, không phải tiền.
                        if (tokens.getOrNull(index + 1)?.normalized in viDongNonMoneyNext) continue
                    }
                    // "vnd" đọc rõ -> tiền chắc chắn, cho mọi giá trị.
                    // "đồng" -> chỉ coi là tiền khi >= 1000 (mệnh giá thực), chặn "hai dòng"->2, "một đồng".
                    val minValue = if (isVnd) 0 else VI_MONEY_MIN
                    val number = findNumberBefore(tokens, index, maxWords = 6, range = minValue..999_999_999, ::parseViNumber, used) ?: continue
                    addReplacement(tokens, number.startIndex, index, "${number.value} VND", replacements, used)
                }
                "la" -> {
                    if (tokens.getOrNull(index - 1)?.normalized != "do") continue
                    val number = findNumberBefore(tokens, index - 1, maxWords = 5, range = 0..999_999, ::parseViNumber, used) ?: continue
                    addReplacement(tokens, number.startIndex, index, "$${number.value}", replacements, used)
                }
            }
        }
    }

    private fun collectVietnameseSafeCardinals(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in 1 until tokens.size) {
            if (tokens[index].normalized !in viSafeCardinalFollowers || index in used) continue
            val number = findNumberBefore(tokens, index, maxWords = 5, range = 0..999_999, ::parseViNumber, used) ?: continue
            addReplacement(tokens, number.startIndex, number.endIndex, number.value.toString(), replacements, used)
        }
    }

    private fun collectEnglishTimes(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        val triggers = setOf("at", "around", "about", "by", "before", "after")
        for (index in 1 until tokens.size) {
            if (tokens[index - 1].normalized !in triggers || index in used) continue
            val hour = findNumberAfter(tokens, index, maxWords = 2, range = 0..23, ::parseEnNumber, used) ?: continue
            val minute = findNumberAfter(tokens, hour.endIndex + 1, maxWords = 2, range = 0..59, ::parseEnNumber, used) ?: continue
            addReplacement(tokens, hour.startIndex, minute.endIndex, "${hour.value}:${minute.value.toString().padStart(2, '0')}", replacements, used)
        }
    }

    private fun collectEnglishDates(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        var index = 0
        while (index < tokens.size) {
            val monthName = enMonths[tokens[index].normalized]
            if (monthName == null || index in used) {
                index += 1
                continue
            }
            val day = findEnglishDayAfter(tokens, index + 1, used)
            if (day == null) {
                index += 1
                continue
            }
            val year = findNumberAfter(tokens, day.endIndex + 1, maxWords = 4, range = 1900..2100, ::parseEnYear, used)
            // may(modal)/march(verb)/august(adj) trùng từ thường: chỉ là tháng khi có
            // giới từ ngày đứng trước HOẶC có năm theo sau. Chặn "I may second that".
            if (tokens[index].normalized in enAmbiguousMonths) {
                val prevIsPrep = tokens.getOrNull(index - 1)?.normalized in enDatePreps
                if (!prevIsPrep && year == null) {
                    index += 1
                    continue
                }
            }
            var endIndex = day.endIndex
            var text = "$monthName ${day.value}"
            if (year != null) {
                endIndex = year.endIndex
                text += ", ${year.value}"
            }
            addReplacement(tokens, index, endIndex, text, replacements, used)
            index = endIndex + 1
        }
    }

    private fun collectEnglishPercentages(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in tokens.indices) {
            if (tokens[index].normalized != "percent") continue
            val number = findNumberBefore(tokens, index, maxWords = 4, range = 0..100, ::parseEnNumber, used) ?: continue
            addReplacement(tokens, number.startIndex, index, "${number.value}%", replacements, used)
        }
    }

    private fun collectEnglishMoney(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in tokens.indices) {
            if (tokens[index].normalized !in setOf("dollar", "dollars")) continue
            val number = findNumberBefore(tokens, index, maxWords = 4, range = 0..999_999, ::parseEnNumber, used) ?: continue
            addReplacement(tokens, number.startIndex, index, "$${number.value}", replacements, used)
        }
    }

    private fun collectEnglishSafeCardinals(
        tokens: List<Token>,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        for (index in 1 until tokens.size) {
            if (tokens[index].normalized !in enSafeCardinalFollowers || index in used) continue
            val number = findNumberBefore(tokens, index, maxWords = 4, range = 0..999_999, ::parseEnNumber, used) ?: continue
            addReplacement(tokens, number.startIndex, number.endIndex, number.value.toString(), replacements, used)
        }
    }

    private fun collectDigitSequences(
        tokens: List<Token>,
        digits: Map<String, Int>,
        minLength: Int,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        var index = 0
        while (index < tokens.size) {
            if (index in used || tokens[index].normalized !in digits) {
                index += 1
                continue
            }
            val start = index
            val builder = StringBuilder()
            while (index < tokens.size && index !in used) {
                val digit = digits[tokens[index].normalized] ?: break
                builder.append(digit)
                index += 1
            }
            val end = index - 1
            if (end - start + 1 >= minLength) {
                addReplacement(tokens, start, end, builder.toString(), replacements, used)
            }
        }
    }

    private fun findNumberBefore(
        tokens: List<Token>,
        endExclusive: Int,
        maxWords: Int,
        range: IntRange,
        parser: (List<String>) -> Int?,
        used: Set<Int>,
    ): NumberMatch? {
        val minStart = maxOf(0, endExclusive - maxWords)
        for (start in minStart until endExclusive) {
            if ((start until endExclusive).any { it in used }) continue
            val value = parser(tokens.subList(start, endExclusive).map { it.normalized })
            if (value != null && value in range) {
                return NumberMatch(start, endExclusive - 1, value)
            }
        }
        return null
    }

    private fun findNumberAfter(
        tokens: List<Token>,
        start: Int,
        maxWords: Int,
        range: IntRange,
        parser: (List<String>) -> Int?,
        used: Set<Int>,
    ): NumberMatch? {
        val maxEnd = minOf(tokens.size, start + maxWords)
        for (end in maxEnd downTo start + 1) {
            if ((start until end).any { it in used }) continue
            val value = parser(tokens.subList(start, end).map { it.normalized })
            if (value != null && value in range) {
                return NumberMatch(start, end - 1, value)
            }
        }
        return null
    }

    private fun findEnglishDayAfter(tokens: List<Token>, start: Int, used: Set<Int>): NumberMatch? {
        val one = tokens.getOrNull(start)?.normalized ?: return null
        enOrdinals[one]?.let { return NumberMatch(start, start, it) }
        if (start + 1 < tokens.size) {
            enOrdinals[one + tokens[start + 1].normalized]?.let { return NumberMatch(start, start + 1, it) }
        }
        return findNumberAfter(tokens, start, maxWords = 2, range = 1..31, ::parseEnNumber, used)
    }

    private fun parseViNumber(words: List<String>): Int? {
        if (words.isEmpty()) return null
        if (words.size == 1) {
            words.single().toIntOrNull()?.let { return it }
        }
        return parseViNumberWithMultipliers(words) ?: parseViUnder1000(words)
    }

    private fun parseViYear(words: List<String>): Int? {
        if (words.size == 1) {
            words.single().toIntOrNull()?.let { return it }
        }
        val digitSequence = words.map { viDigits[it] }
        if (digitSequence.size == 4 && digitSequence.all { it != null }) {
            return digitSequence.filterNotNull().joinToString("").toInt()
        }
        return parseViNumber(words)
    }

    private fun parseViNumberWithMultipliers(words: List<String>): Int? {
        val thousandIndex = words.indexOfFirst { it == "nghin" || it == "ngan" }
        val millionIndex = words.indexOf("trieu")
        return when {
            millionIndex > 0 -> {
                val high = parseViUnder1000(words.subList(0, millionIndex)) ?: return null
                // Phần sau "triệu": rỗng = 0 hợp lệ ("hai triệu"); có token nhưng không phải số = rác -> từ chối.
                val lowWords = words.subList(millionIndex + 1, words.size)
                val low = if (lowWords.isEmpty()) 0 else parseViNumber(lowWords) ?: return null
                high * 1_000_000 + low
            }
            thousandIndex > 0 -> {
                val high = parseViUnder1000(words.subList(0, thousandIndex)) ?: return null
                val lowWords = words.subList(thousandIndex + 1, words.size)
                val low = if (lowWords.isEmpty()) 0 else parseViUnder1000(lowWords) ?: return null
                high * 1_000 + low
            }
            else -> null
        }
    }

    private fun parseViUnder1000(words: List<String>): Int? {
        if (words.isEmpty()) return 0
        val hundredIndex = words.indexOf("tram")
        if (hundredIndex >= 0) {
            // Số < 1000 có đúng 1 chữ số trước "trăm" (hoặc 0). hundredIndex > 1 => có token rác
            // phía trước ("đồng bán được năm trăm") -> từ chối, đừng nuốt rác thành 500.
            if (hundredIndex > 1) return null
            val hundreds = if (hundredIndex == 0) 1 else viDigits[words[hundredIndex - 1]] ?: return null
            // Phần sau "trăm": rỗng = 0 ("năm trăm"); có token không phải số = rác -> từ chối.
            val tailWords = words.subList(hundredIndex + 1, words.size)
            val tail = if (tailWords.isEmpty()) 0 else parseViUnder100(tailWords) ?: return null
            return hundreds * 100 + tail
        }
        return parseViUnder100(words)
    }

    private fun parseViUnder100(words: List<String>): Int? {
        return when (words.size) {
            0 -> 0
            1 -> if (words[0] == "muoi") 10 else viDigits[words[0]]
            2 -> {
                val first = words[0]
                val second = words[1]
                when {
                    first == "muoi" -> 10 + (viDigits[second] ?: return null)
                    first == "le" || first == "linh" -> viDigits[second]
                    second == "muoi" -> (viDigits[first] ?: return null) * 10
                    else -> null
                }
            }
            3 -> {
                if (words[1] != "muoi") return null
                val tens = viDigits[words[0]] ?: return null
                val ones = viDigits[words[2]] ?: return null
                tens * 10 + ones
            }
            else -> null
        }
    }

    private fun parseEnNumber(words: List<String>): Int? {
        if (words.isEmpty()) return null
        var total = 0
        var current = 0
        var consumed = false
        for (word in words) {
            when {
                word in enSmallNumbers -> {
                    current += enSmallNumbers.getValue(word)
                    consumed = true
                }
                word in enTens -> {
                    current += enTens.getValue(word)
                    consumed = true
                }
                word == "hundred" && current > 0 -> {
                    current *= 100
                    consumed = true
                }
                word == "thousand" && current > 0 -> {
                    total += current * 1000
                    current = 0
                    consumed = true
                }
                else -> return null
            }
        }
        return if (consumed) total + current else null
    }

    private fun parseEnYear(words: List<String>): Int? {
        if (words.size >= 3 && words[0] == "twenty") {
            val tail = parseEnNumber(words.drop(1)) ?: return null
            return 2000 + tail
        }
        return parseEnNumber(words)
    }

    private fun addReplacement(
        tokens: List<Token>,
        startIndex: Int,
        endIndex: Int,
        text: String,
        replacements: MutableList<Replacement>,
        used: MutableSet<Int>,
    ) {
        if ((startIndex..endIndex).any { it in used }) return
        replacements.add(
            Replacement(
                start = tokens[startIndex].range.first,
                endInclusive = tokens[endIndex].range.last,
                text = text,
            ),
        )
        used.addAll(startIndex..endIndex)
    }

    private fun applyReplacements(text: String, replacements: List<Replacement>): String {
        if (replacements.isEmpty()) return text
        val out = StringBuilder(text)
        replacements.sortedByDescending { it.start }.forEach { replacement ->
            out.replace(replacement.start, replacement.endInclusive + 1, replacement.text)
        }
        return out.toString()
    }

    private fun tokenize(text: String): List<Token> =
        wordRegex.findAll(text).map {
            Token(
                normalized = stripMarks(it.value),
                raw = it.value.lowercase(Locale.ROOT),
                range = it.range,
            )
        }.toList()

    private fun stripMarks(value: String): String {
        val withoutMarks = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('\u0111', 'd')
            .replace('\u0110', 'D')
        return withoutMarks.lowercase(Locale.ROOT)
    }

    private data class Token(
        val normalized: String,
        val raw: String,
        val range: IntRange,
    )

    private data class NumberMatch(
        val startIndex: Int,
        val endIndex: Int,
        val value: Int,
    )

    private data class Replacement(
        val start: Int,
        val endInclusive: Int,
        val text: String,
    )
}
