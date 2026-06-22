package com.example.translationapp.feature_asr.runtime

import com.example.translationapp.engine.Lang

data class SherpaStreamingModelConfig(
    val lang: Lang,
    val assetDir: String,
    val encoder: String,
    val decoder: String,
    val joiner: String,
    val tokens: String,
    val bpeModel: String,
    val modelType: String,
    val modelingUnit: String,
    val requiredFiles: List<String>,
) {
    fun assetPath(fileName: String): String = "$assetDir/$fileName"

    companion object {
        fun forLang(lang: Lang): SherpaStreamingModelConfig = when (lang) {
            Lang.VI -> SherpaStreamingModelConfig(
                lang = Lang.VI,
                assetDir = "models/asr_streaming/vi",
                encoder = "encoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
                decoder = "decoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
                joiner = "joiner-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
                // The upstream file is named config.json, but it contains the Sherpa token table.
                tokens = "config.json",
                bpeModel = "bpe.model",
                modelType = "zipformer2",
                modelingUnit = "bpe",
                requiredFiles = listOf(
                    "encoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
                    "decoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
                    "joiner-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
                    "config.json",
                    "bpe.model",
                ),
            )

            // NeMo cache-aware streaming fast-conformer (NVIDIA stt_en_fastconformer_hybrid_large_streaming_80ms,
            // transducer branch). No sentencepiece bpe; sherpa auto-detects NeMo via encoder cache_* metadata,
            // so modelType/modelingUnit/bpe are empty (same auto-detect path as ZH).
            Lang.EN -> SherpaStreamingModelConfig(
                lang = Lang.EN,
                assetDir = "models/asr_streaming/en",
                encoder = "encoder.int8.onnx",
                decoder = "decoder.int8.onnx",
                joiner = "joiner.int8.onnx",
                tokens = "tokens.txt",
                bpeModel = "",
                modelType = "",
                modelingUnit = "",
                requiredFiles = listOf(
                    "encoder.int8.onnx",
                    "decoder.int8.onnx",
                    "joiner.int8.onnx",
                    "tokens.txt",
                ),
            )

            Lang.ZH -> SherpaStreamingModelConfig(
                lang = Lang.ZH,
                assetDir = "models/asr_streaming/zh",
                encoder = "encoder-epoch-20-avg-1-chunk-16-left-128.int8.onnx",
                decoder = "decoder-epoch-20-avg-1-chunk-16-left-128.onnx",
                joiner = "joiner-epoch-20-avg-1-chunk-16-left-128.int8.onnx",
                tokens = "tokens.txt",
                bpeModel = "",
                modelType = "",
                modelingUnit = "",
                requiredFiles = listOf(
                    "encoder-epoch-20-avg-1-chunk-16-left-128.int8.onnx",
                    "decoder-epoch-20-avg-1-chunk-16-left-128.onnx",
                    "joiner-epoch-20-avg-1-chunk-16-left-128.int8.onnx",
                    "tokens.txt",
                ),
            )
            Lang.ZH -> error("Chinese ASR is a placeholder in the VI↔ZH interpreter flows")
        }
    }
}
