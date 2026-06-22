package com.example.translationapp.engine

/**
 * Interface contract dùng chung cho 3 module (ASR / MT / TTS).
 * Đây là NGUỒN SỰ THẬT để ghép — xem docs/DEVELOPMENT.md §3.
 * Mỗi kết quả trả kèm latencyMs để log metrics.
 */

enum class Lang { EN, VI, ZH }

enum class SupportedFlow(
    val src: Lang,
    val tgt: Lang,
    val usesPlaceholderAsr: Boolean,
    val usesPlaceholderMt: Boolean,
) {
    EN_TO_VI(Lang.EN, Lang.VI, false, false),
    VI_TO_EN(Lang.VI, Lang.EN, false, false),
    // VI↔ZH: MT thật (pivot qua tiếng Anh trong OnnxTranslator) +
    // ASR tiếng Trung thật (model streaming zh từ nhánh semantic-VAD-streaming).
    VI_TO_ZH(Lang.VI, Lang.ZH, false, false),
    ZH_TO_VI(Lang.ZH, Lang.VI, false, false);

    fun reversed(): SupportedFlow = requireNotNull(from(tgt, src)) {
        "No reverse flow for $this"
    }

    companion object {
        fun from(src: Lang, tgt: Lang): SupportedFlow? =
            entries.firstOrNull { it.src == src && it.tgt == tgt }

        fun targetsFor(src: Lang): List<Lang> =
            entries.filter { it.src == src }.map { it.tgt }
    }
}

data class AsrResult(
    val text: String,
    val lang: Lang,
    // Decode compute wall-time. The streaming per-segment path passes the segment's compute here.
    val latencyMs: Long,
    // Spoken duration of the segment that produced this result (0 when unknown).
    val audioMs: Long = 0L,
    // Trailing wait from last recognized word to finalization (0 when unknown).
    val finalizeLatencyMs: Long = 0L,
)

data class MtResult(val text: String, val latencyMs: Long)

/** pcm: mono float [-1f, 1f] để phát qua AudioTrack. */
class TtsResult(val pcm: FloatArray, val sampleRate: Int, val latencyMs: Long)

/**
 * Metric cho TTS streaming.
 * - firstAudioMs: TTFA (time-to-first-audio) THẬT theo cảm nhận user — đo từ lúc có
 *   text (gồm norm + segment + synth) tới chunk đầu. KHÔNG gồm nạp model (cold-start
 *   đo riêng qua modelLoadMs).
 * - totalMs: tổng thời gian từ lúc có text tới synth xong hết.
 * - audioMs: độ dài audio sinh ra (samples / sampleRate). RTF = totalMs / audioMs.
 * - chunks: số chunk callback đẩy ra.
 * - normMs: thời gian chuẩn hóa CÂU ĐẦU — phần norm nằm trên critical path TTFA
 *   (norm câu sau chạy just-in-time trong gap, không chặn TTFA).
 * - meanChunkGapMs/maxChunkGapMs: khoảng cách giữa 2 chunk liên tiếp phía SYNTH.
 *   maxGap lớn hơn độ dài audio chunk trước -> nguy cơ underrun khi phát.
 */
class StreamMetrics(
    val firstAudioMs: Long,
    val totalMs: Long,
    val audioMs: Long,
    val sampleRate: Int,
    val chunks: Int,
    val normMs: Long = 0,
    val meanChunkGapMs: Long = 0,
    val maxChunkGapMs: Long = 0,
)

/** ASR: PCM 16-bit mono -> text. (Owner: trannhatvi-ai) */
interface AsrEngine {
    fun transcribe(pcm: ShortArray, sampleRate: Int, lang: Lang): AsrResult
}

/** MT: dịch văn bản giữa 2 ngôn ngữ. (Owner: abcdefya) */
interface Translator {
    fun translate(text: String, src: Lang, tgt: Lang): MtResult
}

/** TTS: text -> PCM float. (Owner: Khang-Water) */
interface TtsEngine {
    fun synthesize(text: String, lang: Lang): TtsResult

    /**
     * TTS streaming: gọi onChunk(samples, sampleRate) ngay mỗi khi sinh được 1 chunk
     * -> nghe audio sớm (đo TTFA). onChunk chạy trên thread đang gọi (nền).
     *
     * Default = fallback KHÔNG streaming: synth trọn gói rồi đẩy 1 chunk. Nhờ vậy
     * Stub và mọi impl chưa hỗ trợ streaming vẫn chạy đúng — override để stream thật.
     */
    fun synthesizeStreaming(
        text: String,
        lang: Lang,
        onChunk: (FloatArray, Int) -> Unit,
    ): StreamMetrics {
        val r = synthesize(text, lang)
        onChunk(r.pcm, r.sampleRate)
        val audioMs = if (r.sampleRate > 0) r.pcm.size * 1000L / r.sampleRate else 0L
        return StreamMetrics(
            firstAudioMs = r.latencyMs,
            totalMs = r.latencyMs,
            audioMs = audioMs,
            sampleRate = r.sampleRate,
            chunks = 1,
        )
    }
}
