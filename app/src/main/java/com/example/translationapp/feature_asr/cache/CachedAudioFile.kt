package com.example.translationapp.feature_asr.cache

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CachedAudioFile(
    private val file: File,
    val sampleRate: Int = 16_000,
) {
    val sampleCount: Int
        get() = if (file.exists()) (file.length() / BYTES_PER_SAMPLE).toInt() else 0

    fun append(pcm: ShortArray) {
        file.parentFile?.mkdirs()
        FileOutputStream(file, true).use { out ->
            val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            pcm.forEach { bytes.putShort(it) }
            out.write(bytes.array())
        }
    }

    fun readAll(): ShortArray {
        if (!file.exists()) return ShortArray(0)
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ShortArray(bytes.size / 2)
        for (i in out.indices) out[i] = buffer.short
        return out
    }

    fun audioMs(): Long = sampleCount * 1000L / sampleRate

    private companion object {
        const val BYTES_PER_SAMPLE = 2
    }
}
