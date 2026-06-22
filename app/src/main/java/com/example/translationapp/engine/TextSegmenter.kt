package com.example.translationapp.engine

/**
 * Tách text cho TTS streaming nhằm HẠ TTFA: segment ĐẦU ngắn -> nghe nhanh; các
 * segment sau lớn -> ít overhead per-call + đỡ vỡ ngữ điệu. Ghép các segment lại
 * (modulo whitespace) = input (không mất ký tự).
 *
 * Chỉ ranh giới ĐẦU mới có thể cắt giữa câu (mua TTFA); các ranh giới sau ưu tiên
 * rơi vào dấu câu/cụm tự nhiên.
 *
 * PROSODY > vài chục ms TTFA (nghe tay 2026-06: "What's wrong?" bị cắt "What's" +
 * "wrong?" -> ngữ điệu sập, rất khó nghe). Quy tắc cắt segment đầu:
 *  1. Câu ngắn (<= firstMax + WHOLE_SLACK) -> NGUYÊN câu, không bao giờ cắt.
 *  2. Có dấu cụm [,;:] trong budget -> cắt tại dấu (ranh giới prosody an toàn).
 *  3. Không dấu -> cắt khoảng trắng với cụm DÀI hơn (2*firstMax) cho đỡ cụt.
 *  4. CJK không khoảng trắng: không dấu cụm thì lấy NGUYÊN câu (cắt giữa từ Hán
 *     là tệ nhất; câu CJK thường có 、，nên hiếm khi phải chịu nguyên câu dài).
 */
object TextSegmenter {
    // Ngân sách cắt tại DẤU CỤM của segment đầu (càng nhỏ -> TTFA càng thấp, tới
    // floor per-call VITS ~60ms). Sweep emulator 2026-06 (fm2): 8≈12 (TTFA 63-76ms),
    // 16 (84-105ms), 20 (91-119ms). Đo lại trên ARM thật khi có máy.
    private const val FIRST_MAX = 12
    private const val WHOLE_SLACK = 10     // câu CÓ khoảng trắng <= firstMax+slack: lấy nguyên
    // CJK slack nhỏ hơn nhiều: 1 chữ Hán = 1 âm tiết (~150ms audio) — 22 "chars" CJK
    // = 3.4s audio, không thể tính whole như 22 chars latin (~1.3s). Thấy thật ở
    // zh_edge_enum: 22 chữ có '、' mà vẫn whole -> TTFA 508ms.
    private const val CJK_WHOLE_SLACK = 2
    internal const val REST_MAX = 160      // ngân sách các segment sau
    // Segment NGAY SAU chunk đầu: budget nhỏ để synth xong TRƯỚC khi audio chunk đầu
    // phát cạn. REST 160 từng tạo gap 2.5s > audio chunk đầu 1.4s = underrun chắc chắn
    // (vi_edge_long_nocomma). 64 chars synth ~1.2s < audio chunk đầu ~1.4-2s.
    private const val SECOND_MAX = 64
    private const val MIN_SEG = 5          // segment đầu ngắn hơn mức này -> gộp vào sau

    // Tách câu sau dấu kết câu. Giữ dấu ở câu trước. Latin [.!?…] BẮT BUỘC có khoảng
    // trắng theo sau ("3.5", "v2.0.1", "Wait..." không bị xé đôi — \s* cũ match chuỗi
    // rỗng từng tách "3.5" -> "3."+"5" làm norm VI đọc sai số); CJK [。！？] không cần
    // khoảng trắng. Known gap: viết tắt có dấu chấm ("Mr. Smith", "TS. Nguyễn") vẫn
    // tách sai — cần danh sách viết tắt, chưa làm.
    private val SENTENCE_END = Regex("(?<=[.!?…])\\s+|(?<=[。！？])\\s*")

    /** Tách text thô thành câu (giữ dấu kết câu). Dùng cho norm-theo-câu trước TTS. */
    fun splitSentences(text: String): List<String> =
        text.trim().split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }

    // Dấu cắt cho chế độ marksOnly. CJK luôn cắt (không có space). Latin chỉ cắt khi
    // theo sau là khoảng trắng/hết chuỗi -> "3.5", "1,000" (không có space sau dấu) không bị xé.
    private val LATIN_MARKS = setOf('.', '!', '?', '…', ',', ';', ':')
    private val CJK_MARKS = setOf('。', '！', '？', '，', '；', '：', '、')

    /**
     * Cắt CHỈ tại dấu (câu + cụm), giữ dấu ở mảnh trước, không động vào khoảng trắng.
     * Mảnh đầu cụt (< MIN_SEG, vd "Vâng,") gộp vào mảnh sau để khỏi có chunk lẻ tẻ.
     */
    private fun segmentByMarksOnly(t: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (i in t.indices) {
            val ch = t[i]
            sb.append(ch)
            val nextIsBreak = i + 1 >= t.length || t[i + 1].isWhitespace()
            val cut = ch in CJK_MARKS || (ch in LATIN_MARKS && nextIsBreak)
            if (cut) {
                sb.toString().trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
                sb.setLength(0)
            }
        }
        sb.toString().trim().takeIf { it.isNotEmpty() }?.let { out.add(it) }
        if (out.size >= 2 && out[0].length < MIN_SEG) {
            out[1] = out[0] + " " + out[1]
            out.removeAt(0)
        }
        return out
    }

    /**
     * firstMax: ngân sách segment đầu — tham số hoá để bench sweep (TtsDeviceBench).
     * marksOnly: chỉ cắt tại DẤU câu/cụm, KHÔNG cắt khoảng trắng. Bật cho tiếng Việt:
     * dấu cách VI nằm GIỮA âm tiết (kể cả trong 1 từ ghép "chuyên gia") nên cắt space =
     * cắt giữa từ -> mỗi mảnh là 1 lượt VITS riêng -> ngữ điệu gãy. Cắt theo dấu (nơi
     * prosody vốn ngắt) là cách Piper định stream. Đổi lại: câu dài không dấu -> 1 segment
     * (TTFA cao hơn, nhưng nghe liền). Yêu cầu MT output có dấu câu (punc model trước MT).
     */
    fun segment(text: String, firstMax: Int = FIRST_MAX, marksOnly: Boolean = false): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        if (marksOnly) return segmentByMarksOnly(t)
        if (t.length <= firstMax + wholeSlack(t)) return listOf(t)

        val sentences = t.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<String>()

        val first = sentences.first()
        val cut = firstCut(first, firstMax)
        if (cut == null) {
            // Câu ngắn / không có ranh giới an toàn -> nguyên câu (prosody > TTFA).
            out.add(first)
        } else {
            // firstCut đảm bảo seg đầu >= MIN_SEG (vượt budget 1 chút còn hơn rơi vào
            // rule gộp bên dưới rồi dính nguyên câu dài -> TTFA nổ; thấy ở sweep fm08).
            out.add(first.substring(0, cut).trim())
            val rest = first.substring(cut).trim()
            if (rest.isNotEmpty()) packLong(rest, out)
        }
        for (i in 1 until sentences.size) packLong(sentences[i], out)

        // Chốt chặn cuối: segment đầu vẫn quá ngắn (câu đầu vốn cụt) -> gộp vào sau
        // (tránh chunk đầu cụt -> underrun).
        if (out.size >= 2 && out[0].length < MIN_SEG) {
            out[1] = out[0] + " " + out[1]
            out.removeAt(0)
        }
        return out
    }

    /**
     * Điểm cắt segment ĐẦU, null = ĐỪNG cắt (lấy nguyên câu). Thứ tự ưu tiên:
     * câu ngắn -> null; dấu cụm trong [MIN_SEG..limit] -> cắt tại dấu; khoảng trắng
     * trong budget rộng hơn (2*max, cụm trọn vẹn đỡ cụt) -> cắt; CJK không khoảng
     * trắng/không dấu -> null. Cắt luôn >= MIN_SEG -> không bị rule gộp nuốt.
     */
    private fun firstCut(s: String, max: Int): Int? {
        if (s.length <= max + wholeSlack(s)) return null
        // Dấu cụm quét trong budget RỘNG (2*max): dấu tại vị trí 13-24 vẫn tốt hơn
        // nguyên câu (zh_edge_numbers: '，' tại 13 lọt lưới scan [5..12] cũ -> whole).
        // Lấy dấu SỚM NHẤT >= MIN_SEG: TTFA thấp nhất mà prosody vẫn chuẩn (tại dấu).
        val wideLimit = minOf(max * 2, s.length)
        for (i in MIN_SEG..wideLimit) {
            if (isClauseMark(s[i - 1])) return i
        }
        // Không dấu cụm: khoảng trắng với budget rộng (cụm trọn vẹn nghe đỡ cụt
        // hơn là cắt sát 2 từ; nghe tay 2026-06).
        val sp = s.lastIndexOf(' ', wideLimit - 1)
        if (sp >= MIN_SEG) return sp + 1
        // Boundary dưới wideLimit quá ngắn -> khoảng trắng ĐẦU TIÊN sau đó.
        val fwd = s.indexOf(' ', wideLimit)
        if (fwd > 0) return fwd + 1
        // Câu không khoảng trắng (CJK/1 từ dài) + không dấu cụm -> nguyên câu:
        // cắt cứng giữa từ Hán phá phát âm, tệ hơn chờ thêm vài trăm ms.
        return null
    }

    /**
     * Gói 1 câu (dài) thành segments, cắt ở ranh giới cụm/từ. Budget TĂNG DẦN:
     * segment ngay sau chunk đầu (out.size==1) chỉ SECOND_MAX để synth kịp trước
     * khi audio chunk đầu cạn; từ đó trở đi REST_MAX.
     */
    private fun packLong(sentence: String, out: MutableList<String>) {
        var rest = sentence
        while (true) {
            val budget = if (out.size == 1) SECOND_MAX else REST_MAX
            if (rest.length <= budget) break
            val cut = boundaryBefore(rest, budget)
            out.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
    }

    /** Slack cho phép lấy nguyên câu: CJK (không khoảng trắng) ít hơn hẳn latin. */
    private fun wholeSlack(s: String): Int =
        if (s.contains(' ')) WHOLE_SLACK else CJK_WHOLE_SLACK

    /**
     * Trả index cắt trong [1..limit]: ưu tiên ngay SAU dấu cụm [,;:], rồi tới khoảng
     * trắng cuối; không có thì cắt cứng tại limit. Luôn >=1 để tiến triển.
     */
    private fun boundaryBefore(s: String, max: Int): Int {
        val limit = minOf(max, s.length)
        for (i in limit downTo 1) {
            if (isClauseMark(s[i - 1])) return i
        }
        val sp = s.lastIndexOf(' ', limit - 1)
        if (sp > 0) return sp + 1
        return limit
    }

    // Gồm '、' (ngắt liệt kê CJK): câu ZH không có '，' vẫn thường có '、' -> thêm
    // điểm cắt an toàn, đỡ rơi vào nhánh nguyên-câu (TTFA cao).
    private fun isClauseMark(c: Char): Boolean =
        c == ',' || c == ';' || c == ':' || c == '，' || c == '；' || c == '：' || c == '、'
}
