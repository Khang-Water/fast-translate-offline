package com.example.translationapp.audio

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.roundToInt

data class WavPcm(
    val pcm: ShortArray,
    val sampleRate: Int,
)

class WavReader {
    fun read(input: InputStream): WavPcm {
        val bytes = input.use { it.readBytesCompat() }
        require(bytes.size >= 44) { "WAV file is too small" }
        require(bytes.ascii(0, 4) == "RIFF" && bytes.ascii(8, 4) == "WAVE") {
            "Unsupported WAV header"
        }

        var offset = 12
        var fmt: FmtChunk? = null
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val id = bytes.ascii(offset, 4)
            val size = bytes.u32le(offset + 4).toInt()
            val payload = offset + 8
            require(payload + size <= bytes.size) { "Invalid WAV chunk size" }
            when (id) {
                "fmt " -> fmt = parseFmt(bytes, payload, size)
                "data" -> {
                    dataOffset = payload
                    dataSize = size
                }
            }
            offset = payload + size + (size % 2)
        }

        val format = requireNotNull(fmt) { "Missing WAV fmt chunk" }
        require(dataOffset >= 0 && dataSize > 0) { "Missing WAV data chunk" }
        require(format.channelCount > 0) { "Invalid WAV channel count" }
        require(format.blockAlign > 0) { "Invalid WAV block alignment" }
        require(format.sampleRate > 0) { "Invalid WAV sample rate" }

        val mono = decodeMonoPcm16(bytes, dataOffset, dataSize, format)
        return WavPcm(resampleTo16k(mono, format.sampleRate), TARGET_SAMPLE_RATE)
    }

    private fun parseFmt(bytes: ByteArray, offset: Int, size: Int): FmtChunk {
        require(size >= 16) { "Invalid WAV fmt chunk" }
        return FmtChunk(
            audioFormat = bytes.u16le(offset),
            channelCount = bytes.u16le(offset + 2),
            sampleRate = bytes.u32le(offset + 4).toInt(),
            blockAlign = bytes.u16le(offset + 12),
            bitsPerSample = bytes.u16le(offset + 14),
        )
    }

    private fun decodeMonoPcm16(bytes: ByteArray, dataOffset: Int, dataSize: Int, format: FmtChunk): ShortArray {
        val frameCount = dataSize / format.blockAlign
        val out = ShortArray(frameCount)
        for (frame in 0 until frameCount) {
            var sum = 0
            for (channel in 0 until format.channelCount) {
                sum += readChannelSample(bytes, dataOffset + frame * format.blockAlign, channel, format)
            }
            out[frame] = (sum / format.channelCount).toShort()
        }
        return out
    }

    private fun readChannelSample(bytes: ByteArray, frameOffset: Int, channel: Int, format: FmtChunk): Int {
        val bytesPerSample = format.bitsPerSample / 8
        val offset = frameOffset + channel * bytesPerSample
        return when (format.audioFormat) {
            AUDIO_FORMAT_PCM -> readPcmSample(bytes, offset, format.bitsPerSample)
            AUDIO_FORMAT_IEEE_FLOAT -> readFloatSample(bytes, offset, format.bitsPerSample)
            else -> error("Only PCM or IEEE float WAV is supported")
        }
    }

    private fun readPcmSample(bytes: ByteArray, offset: Int, bitsPerSample: Int): Int =
        when (bitsPerSample) {
            16 -> bytes.i16le(offset)
            24 -> (bytes.i24le(offset) / 256).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            32 -> (bytes.i32le(offset) / 65536).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            else -> error("Only PCM16/PCM24/PCM32 WAV is supported")
        }

    private fun readFloatSample(bytes: ByteArray, offset: Int, bitsPerSample: Int): Int {
        require(bitsPerSample == 32) { "Only float32 WAV is supported" }
        val value = Float.fromBits(bytes.i32le(offset))
        return (value.coerceIn(-1.0f, 1.0f) * Short.MAX_VALUE).roundToInt()
    }

    private fun resampleTo16k(input: ShortArray, sampleRate: Int): ShortArray {
        if (sampleRate == TARGET_SAMPLE_RATE) return input
        if (input.isEmpty()) return input

        val outSize = ((input.size.toLong() * TARGET_SAMPLE_RATE) / sampleRate).coerceAtLeast(1).toInt()
        val out = ShortArray(outSize)
        for (i in out.indices) {
            val src = i.toDouble() * sampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
            val left = src.toInt().coerceIn(0, input.lastIndex)
            val right = (left + 1).coerceAtMost(input.lastIndex)
            val fraction = src - left
            val value = input[left] * (1.0 - fraction) + input[right] * fraction
            out[i] = value.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private data class FmtChunk(
        val audioFormat: Int,
        val channelCount: Int,
        val sampleRate: Int,
        val blockAlign: Int,
        val bitsPerSample: Int,
    )

    private companion object {
        const val TARGET_SAMPLE_RATE = 16_000
        const val AUDIO_FORMAT_PCM = 1
        const val AUDIO_FORMAT_IEEE_FLOAT = 3
    }
}

private fun InputStream.readBytesCompat(): ByteArray {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val n = read(chunk)
        if (n <= 0) break
        buffer.write(chunk, 0, n)
    }
    return buffer.toByteArray()
}

private fun ByteArray.ascii(offset: Int, length: Int): String =
    copyOfRange(offset, offset + length).toString(Charsets.US_ASCII)

private fun ByteArray.u16le(offset: Int): Int =
    (this[offset].toInt() and 0xff) or ((this[offset + 1].toInt() and 0xff) shl 8)

private fun ByteArray.u32le(offset: Int): Long =
    (this[offset].toLong() and 0xffL) or
        ((this[offset + 1].toLong() and 0xffL) shl 8) or
        ((this[offset + 2].toLong() and 0xffL) shl 16) or
        ((this[offset + 3].toLong() and 0xffL) shl 24)

private fun ByteArray.i16le(offset: Int): Int =
    (u16le(offset).toShort()).toInt()

private fun ByteArray.i24le(offset: Int): Int {
    val raw = (this[offset].toInt() and 0xff) or
        ((this[offset + 1].toInt() and 0xff) shl 8) or
        ((this[offset + 2].toInt() and 0xff) shl 16)
    return if ((raw and 0x800000) != 0) raw or -0x1000000 else raw
}

private fun ByteArray.i32le(offset: Int): Int =
    (this[offset].toInt() and 0xff) or
        ((this[offset + 1].toInt() and 0xff) shl 8) or
        ((this[offset + 2].toInt() and 0xff) shl 16) or
        ((this[offset + 3].toInt() and 0xff) shl 24)
