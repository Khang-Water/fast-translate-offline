package com.example.translationapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsVoiceConfigTest {
    @Test
    fun configuresChinesePiperVoice() {
        val config = ttsVoiceConfig(Lang.ZH)

        assertEquals("models/tts/zh", config.subDir)
        assertEquals("zh_CN-huayan-x_low.onnx", config.modelFile)
        assertEquals("lexicon.txt", config.lexiconFile)
        assertNull(config.dataDir)
        assertTrue(config.ruleFstFiles.isEmpty())
    }

    @Test
    fun configuresCurrentEnglishAndVietnameseVoices() {
        assertEquals("en_US-amy-medium.onnx", ttsVoiceConfig(Lang.EN).modelFile)
        assertEquals("vi_VN-vais1000-medium.onnx", ttsVoiceConfig(Lang.VI).modelFile)
    }
}
