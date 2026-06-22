package com.example.translationapp.feature_asr.runtime

import android.os.Debug

object RuntimeStats {
    fun currentPssMb(): Long? =
        runCatching {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            info.totalPss / 1024L
        }.getOrNull()

    /** Native heap allocated (MB). Tracks ONNX/sherpa off-heap arenas the JVM heap misses. */
    fun nativeHeapMb(): Long? =
        runCatching { Debug.getNativeHeapAllocatedSize() / (1024L * 1024L) }.getOrNull()
}
