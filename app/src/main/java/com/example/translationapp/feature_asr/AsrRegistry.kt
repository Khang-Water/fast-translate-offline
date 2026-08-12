package com.example.translationapp.feature_asr

import android.content.Context
import com.example.translationapp.engine.Lang
import com.example.translationapp.feature_asr.runtime.SherpaStreamingModelConfig
import com.example.translationapp.feature_asr.streaming.SherpaOnlineStreamingRecognizer
import com.example.translationapp.feature_asr.streaming.StreamingAsrRecognizer

class AsrRegistry(
    private val appContext: Context,
) {
    private val streamingRecognizers = mutableMapOf<Lang, StreamingAsrRecognizer>()
    private val warmedLanguages = mutableSetOf<Lang>()
    private val loadMs = mutableMapOf<Lang, Long>()

    @Synchronized
    fun getStreamingRecognizer(lang: Lang): StreamingAsrRecognizer =
        streamingRecognizers.getOrPut(lang) {
            val start = System.nanoTime()
            val config = SherpaStreamingModelConfig.forLang(lang)
            validateStreamingAssets(config)
            SherpaOnlineStreamingRecognizer(appContext.assets, config).also {
                loadMs[lang] = (System.nanoTime() - start) / 1_000_000
            }
        }

    @Synchronized
    fun warmUp(lang: Lang) {
        getStreamingRecognizer(lang).warmUp()
        warmedLanguages += lang
    }

    @Synchronized
    fun isLoaded(lang: Lang): Boolean = streamingRecognizers.containsKey(lang)

    @Synchronized
    fun isWarmedUp(lang: Lang): Boolean = lang in warmedLanguages

    fun modelLoadMs(lang: Lang): Long = loadMs[lang] ?: 0L

    @Synchronized
    fun releaseExcept(keep: Set<Lang>) {
        val streamingVictims = streamingRecognizers.keys.filter { it !in keep }
        streamingVictims.forEach { lang ->
            streamingRecognizers.remove(lang)?.release()
            warmedLanguages.remove(lang)
            loadMs.remove(lang)
        }
    }

    @Synchronized
    fun release() {
        streamingRecognizers.values.forEach { it.release() }
        streamingRecognizers.clear()
        warmedLanguages.clear()
        loadMs.clear()
    }

    private fun validateStreamingAssets(config: SherpaStreamingModelConfig) {
        val files = appContext.assets.list(config.assetDir)?.toSet() ?: emptySet()
        if (files.isEmpty()) {
            throw IllegalStateException(
                "Missing streaming ASR model assets: ${config.assetDir}.",
            )
        }
        val missing = config.requiredFiles.filterNot { it in files }
        if (missing.isNotEmpty()) {
            throw IllegalStateException(
                "Missing streaming ASR model files in ${config.assetDir}: ${missing.joinToString()}.",
            )
        }
    }
}
