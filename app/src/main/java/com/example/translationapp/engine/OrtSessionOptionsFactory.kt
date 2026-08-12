package com.example.translationapp.engine

import ai.onnxruntime.OrtSession

object OrtSessionOptionsFactory {
    fun lowMemory(intraOpThreads: Int = InferenceThreadPolicy.ort): OrtSession.SessionOptions =
        OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(intraOpThreads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
            addConfigEntry("arena_extend_strategy", "kSameAsRequested")
        }
}
