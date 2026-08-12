package com.example.translationapp.pipeline

import com.example.translationapp.engine.AsrEngine
import com.example.translationapp.engine.AsrResult
import com.example.translationapp.engine.Lang
import com.example.translationapp.engine.MtResult
import com.example.translationapp.engine.StreamMetrics
import com.example.translationapp.engine.SupportedFlow
import com.example.translationapp.engine.Translator
import com.example.translationapp.engine.TtsEngine
import com.example.translationapp.engine.TtsResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class PipelineOrchestratorTest {
    @Test
    fun runFromAsrContinuesPipelineWithoutCallingOfflineAsr() = runBlocking {
        val translator = RecordingTranslator()
        val tts = RecordingTtsEngine()
        val sink = RecordingAudioSink()
        val orchestrator = PipelineOrchestrator(
            asr = ThrowingAsrEngine(),
            mt = translator,
            tts = tts,
            sink = sink,
        )

        val result = orchestrator.runFromAsr(
            asrResult = AsrResult(text = "xin chao", lang = Lang.VI, latencyMs = 42),
            flow = SupportedFlow.VI_TO_EN,
        )

        assertEquals("xin chao", result.srcText)
        assertEquals("translated:xin chao", result.tgtText)
        assertEquals(42, result.asrMs)
        assertEquals(Lang.VI, translator.src)
        assertEquals(Lang.EN, translator.tgt)
        assertEquals("xin chao", translator.text)
        assertEquals("translated:xin chao", tts.text)
        assertEquals(listOf("start:16000", "chunk:2", "done"), sink.events)
    }

    @Test
    fun runFromAsrNormalizesVietnameseClockPhraseBeforeMt() = runBlocking {
        val translator = RecordingTranslator()
        val orchestrator = PipelineOrchestrator(
            asr = ThrowingAsrEngine(),
            mt = translator,
            tts = RecordingTtsEngine(),
            sink = RecordingAudioSink(),
        )

        val result = orchestrator.runFromAsr(
            asrResult = AsrResult(text = "bay gio la ba gio nam muoi lam", lang = Lang.VI, latencyMs = 11),
            flow = SupportedFlow.VI_TO_EN,
        )

        assertEquals("bay gio la 3:55", result.srcText)
        assertEquals("bay gio la 3:55", translator.text)
        assertEquals("translated:bay gio la 3:55", result.tgtText)
    }

    @Test
    fun runFromAsrUsesRealMtForViToZh() = runBlocking {
        val translator = RecordingTranslator()
        val tts = RecordingTtsEngine()
        val sink = RecordingAudioSink()
        val orchestrator = PipelineOrchestrator(
            mt = translator,
            tts = tts,
            sink = sink,
        )

        val result = orchestrator.runFromAsr(
            asrResult = AsrResult(text = "xin chao", lang = Lang.VI, latencyMs = 1),
            flow = SupportedFlow.VI_TO_ZH,
        )

        assertEquals("xin chao", result.srcText)
        assertEquals("translated:xin chao", result.tgtText)
        assertEquals(Lang.VI, result.src)
        assertEquals(Lang.ZH, result.tgt)
        assertEquals(Lang.VI, translator.src)
        assertEquals(Lang.ZH, translator.tgt)
        assertEquals("translated:xin chao", tts.text)
    }

    @Test
    fun runFromAsrUsesStreamingChineseAsrAndRealMtForZhToVi() = runBlocking {
        val translator = RecordingTranslator()
        val tts = RecordingTtsEngine()
        val sink = RecordingAudioSink()
        val orchestrator = PipelineOrchestrator(
            asr = ThrowingAsrEngine(),
            mt = translator,
            tts = tts,
            sink = sink,
        )

        val result = orchestrator.runFromAsr(
            asrResult = AsrResult(text = "你好，这是中文流式识别。", lang = Lang.ZH, latencyMs = 99),
            flow = SupportedFlow.ZH_TO_VI,
        )

        assertEquals("你好，这是中文流式识别。", result.srcText)
        assertEquals("translated:你好，这是中文流式识别。", result.tgtText)
        assertEquals(Lang.ZH, result.src)
        assertEquals(Lang.VI, result.tgt)
        assertEquals(Lang.ZH, translator.src)
        assertEquals(Lang.VI, translator.tgt)
        assertEquals("translated:你好，这是中文流式识别。", tts.text)
        assertEquals("translated:你好，这是中文流式识别。", result.ttsInputText)
    }

    @Test
    fun runFromAsrNormalizesVietnameseTtsInputOnlyForViTarget() = runBlocking {
        val viTranslator = FixedTranslator("Hôm nay là 25/12/2023 lúc 14:30")
        val viTts = RecordingTtsEngine()
        val viResult = PipelineOrchestrator(
            asr = ThrowingAsrEngine(),
            mt = viTranslator,
            tts = viTts,
            sink = RecordingAudioSink(),
        ).runFromAsr(
            asrResult = AsrResult(text = "today", lang = Lang.EN, latencyMs = 1),
            flow = SupportedFlow.EN_TO_VI,
        )

        assertEquals(
            "hôm nay là ngày hai mươi lăm tháng mười hai năm hai nghìn không trăm hai mươi ba lúc mười bốn giờ ba mươi phút",
            viTts.text,
        )
        assertEquals(viTts.text, viResult.ttsInputText)

        val enTranslator = FixedTranslator("Price is 50.000đ")
        val enTts = RecordingTtsEngine()
        PipelineOrchestrator(
            asr = ThrowingAsrEngine(),
            mt = enTranslator,
            tts = enTts,
            sink = RecordingAudioSink(),
        ).runFromAsr(
            asrResult = AsrResult(text = "gia", lang = Lang.VI, latencyMs = 1),
            flow = SupportedFlow.VI_TO_EN,
        )

        assertEquals("Price is 50.000đ", enTts.text)
    }

    private class ThrowingAsrEngine : AsrEngine {
        override fun transcribe(pcm: ShortArray, sampleRate: Int, lang: Lang): AsrResult {
            fail("MainActivity streaming path should not call offline ASR")
            error("unreachable")
        }
    }

    private class RecordingTranslator : Translator {
        var text: String? = null
        var src: Lang? = null
        var tgt: Lang? = null

        override fun translate(text: String, src: Lang, tgt: Lang): MtResult {
            this.text = text
            this.src = src
            this.tgt = tgt
            return MtResult(text = "translated:$text", latencyMs = 7)
        }
    }

    private class FixedTranslator(private val output: String) : Translator {
        override fun translate(text: String, src: Lang, tgt: Lang): MtResult =
            MtResult(text = output, latencyMs = 7)
    }

    private class RecordingTtsEngine : TtsEngine {
        var text: String? = null

        override fun synthesize(text: String, lang: Lang): TtsResult =
            TtsResult(floatArrayOf(0f), 16000, 3)

        override fun synthesizeStreaming(
            text: String,
            lang: Lang,
            onChunk: (FloatArray, Int) -> Unit,
        ): StreamMetrics {
            this.text = text
            onChunk(floatArrayOf(0.1f, 0.2f), 16000)
            return StreamMetrics(firstAudioMs = 3, totalMs = 5, audioMs = 1, sampleRate = 16000, chunks = 1)
        }
    }

    private class RecordingAudioSink : AudioSink {
        val events = mutableListOf<String>()

        override fun onStart(sampleRate: Int) {
            events.add("start:$sampleRate")
        }

        override fun onChunk(pcm: FloatArray) {
            events.add("chunk:${pcm.size}")
        }

        override fun onDone() {
            events.add("done")
        }
    }
}
