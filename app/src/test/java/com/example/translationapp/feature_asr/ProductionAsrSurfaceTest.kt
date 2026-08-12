package com.example.translationapp.feature_asr

import com.example.translationapp.engine.Lang
import com.example.translationapp.engine.SupportedFlow
import com.example.translationapp.engine.ttsVoiceConfig
import com.example.translationapp.feature_asr.runtime.SherpaStreamingModelConfig
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductionAsrSurfaceTest {
    private val mainDir = File("src/main")
    private val projectDir = File("..").canonicalFile

    @Test
    fun productionSourceDoesNotExposeOfflineAsrSurface() {
        assertTrue("Expected app/src/main to exist", mainDir.isDirectory)

        val sourceText = mainDir
            .walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "xml") }
            .joinToString(separator = "\n") { it.readText() }

        val forbidden = listOf(
            "AsrEngineSherpa",
            "SherpaOfflineRecognizer",
            "OfflineAsrRecognizer",
            "fun getRecognizer(",
            "OfflineWhisper",
            "models/asr/",
        )

        forbidden.forEach { token ->
            assertFalse("Production ASR must stay streaming-only; found '$token'", sourceText.contains(token))
        }
    }

    @Test
    fun productionSourceDoesNotDeclareNetworkAccess() {
        assertTrue("Expected app/src/main to exist", mainDir.isDirectory)

        val sourceText = mainDir
            .walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "xml") }
            .joinToString(separator = "\n") { it.readText() }

        val forbidden = listOf(
            "android.permission.INTERNET",
            "OkHttp",
            "Retrofit",
            "HttpURLConnection",
            "URLConnection",
            "Socket(",
        )

        forbidden.forEach { token ->
            assertFalse("Production app must not depend on network access; found '$token'", sourceText.contains(token))
        }
    }

    @Test
    fun productionAssetsContainStreamingAsrOnly() {
        val assetsDir = File(mainDir, "assets/models")
        assertTrue("Expected assets/models to exist", assetsDir.isDirectory)

        assertTrue(
            "Expected streaming ASR assets",
            File(assetsDir, "asr_streaming").isDirectory,
        )
        assertFalse(
            "Offline ASR assets must not be packaged",
            listOf("asr", "asr_offline").any { File(assetsDir, it).exists() },
        )
    }

    @Test
    fun setupScriptDownloadsConfiguredStreamingAsrAssets() {
        val setupScript = File(projectDir, "scripts/setup-asr-models.sh")
        assertTrue("Expected ASR setup script to exist", setupScript.isFile)

        val scriptText = setupScript.readText()
        assertTrue(
            "ASR setup must install production streaming assets",
            scriptText.contains("app/src/main/assets/models/asr_streaming"),
        )
        assertFalse(
            "ASR setup must not install legacy offline ASR assets",
            scriptText.contains("asr_offline"),
        )

        listOf(Lang.VI, Lang.EN, Lang.ZH).forEach { lang ->
            val config = SherpaStreamingModelConfig.forLang(lang)
            assertTrue(
                "ASR setup must create ${config.assetDir}",
                scriptText.contains(config.assetDir.removePrefix("models/")),
            )
            config.requiredFiles.forEach { fileName ->
                assertTrue(
                    "ASR setup script must mention required $lang model file: $fileName",
                    scriptText.contains(fileName),
                )
            }
        }
    }

    @Test
    fun chineseStreamingAsrUsesOfficialStreamingAssets() {
        val config = SherpaStreamingModelConfig.forLang(Lang.ZH)

        assertTrue(
            "ZH ASR encoder must be quantized or fp16",
            config.encoder.endsWith(".int8.onnx") || config.encoder.endsWith(".fp16.onnx"),
        )
        assertTrue(
            "ZH ASR decoder must match the upstream multi-zh-hans Sherpa command",
            config.decoder == "decoder-epoch-20-avg-1-chunk-16-left-128.onnx",
        )
        assertTrue(
            "ZH ASR modelType must match the upstream multi-zh-hans Sherpa command",
            config.modelType.isEmpty(),
        )
        assertTrue(
            "ZH ASR modelingUnit must match the upstream multi-zh-hans Sherpa command",
            config.modelingUnit.isEmpty(),
        )
        assertTrue(
            "ZH ASR must not pass bpe.model as bpeVocab",
            config.bpeModel.isEmpty(),
        )
        assertTrue(
            "ZH ASR joiner must be quantized or fp16",
            config.joiner.endsWith(".int8.onnx") || config.joiner.endsWith(".fp16.onnx"),
        )
    }

    @Test
    fun chineseSourceFlowUsesRealStreamingAsr() {
        assertFalse(
            "Chinese source flow must use real streaming ASR, not placeholder ASR",
            SupportedFlow.ZH_TO_VI.usesPlaceholderAsr,
        )
    }

    @Test
    fun setupScriptDocumentsConfiguredTtsAssets() {
        val setupScript = File(projectDir, "scripts/setup-libs.sh")
        assertTrue("Expected library setup script to exist", setupScript.isFile)

        val scriptText = setupScript.readText()
        listOf(Lang.EN, Lang.ZH).forEach { lang ->
            val voice = ttsVoiceConfig(lang)
            assertTrue(
                "TTS setup script must mention required $lang voice: ${voice.modelFile}",
                scriptText.contains(voice.modelFile),
            )
        }

        val viVoice = ttsVoiceConfig(Lang.VI)
        assertTrue(
            "TTS setup script must fetch configured VI voice: ${viVoice.modelFile}",
            scriptText.contains(viVoice.modelFile),
        )
        assertFalse(
            "TTS setup script must not depend on the local custom VI voice",
            scriptText.contains("vi-custom_voice") || scriptText.contains("vi-custom.onnx"),
        )
    }

    @Test
    fun productionSourceDoesNotDependOnPrivateVinttsNormalizer() {
        val sourceText = listOf(
            File(projectDir, "app/build.gradle.kts"),
            File(projectDir, "scripts/setup-libs.sh"),
            File(projectDir, "app/src/main/java"),
        ).flatMap { root ->
            if (root.isFile) listOf(root) else root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }.joinToString(separator = "\n") { it.readText() }

        listOf("vintts-norm", "VINTTS_KEY", "vintts.key", "com.vinbdi.vintts_norm").forEach { token ->
            assertFalse("Public build must not reference private normalizer token '$token'", sourceText.contains(token))
        }
    }
}
