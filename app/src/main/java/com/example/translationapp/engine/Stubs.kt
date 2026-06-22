package com.example.translationapp.engine

import android.util.Log
import kotlin.math.PI
import kotlin.math.sin

/**
 * Stub implementations để app shell chạy được TRƯỚC khi module thật xong.
 * 3 người thay thế dần bằng implementation thật (sherpa-onnx / ONNX Runtime).
 */

private const val TAG = "EngineStub"

/** ASR giả: trả text cố định. Production ASR dùng StreamingAsrSession. */
class StubAsrEngine : AsrEngine {
    override fun transcribe(pcm: ShortArray, sampleRate: Int, lang: Lang): AsrResult {
        val start = System.nanoTime()
        Log.d(TAG, "ASR stub: ${pcm.size} samples @ ${sampleRate}Hz, lang=$lang")
        val text = if (lang == Lang.EN) "Hello, this is a test." else "Xin chào, đây là bản thử."
        return AsrResult(text, lang, (System.nanoTime() - start) / 1_000_000)
    }
}

/** MT giả: nối nhãn. Thay bằng OPUS-MT ONNX + ONNX Runtime. */
class StubTranslator : Translator {
    override fun translate(text: String, src: Lang, tgt: Lang): MtResult {
        val start = System.nanoTime()
        val out = "[$src->$tgt] $text"
        return MtResult(out, (System.nanoTime() - start) / 1_000_000)
    }
}

/**
 * TTS giả: sinh 0.4s sine 440Hz để có tiếng "bíp" xác nhận luồng.
 * THAY bằng sherpa-onnx OfflineTts (Piper) — xem TtsEngineSherpa.kt.TODO.
 */
class StubTtsEngine(private val sampleRate: Int = 22050) : TtsEngine {
    override fun synthesize(text: String, lang: Lang): TtsResult {
        val start = System.nanoTime()
        val n = (sampleRate * 0.4).toInt()
        val pcm = FloatArray(n) { i -> 0.2f * sin(2.0 * PI * 440.0 * i / sampleRate).toFloat() }
        Log.d(TAG, "TTS stub: synth '$text' ($lang) -> $n samples")
        return TtsResult(pcm, sampleRate, (System.nanoTime() - start) / 1_000_000)
    }
}
