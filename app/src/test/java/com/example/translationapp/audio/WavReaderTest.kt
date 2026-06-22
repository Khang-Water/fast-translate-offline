package com.example.translationapp.audio

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class WavReaderTest {
    @Test
    fun readsPcm16Mono16kWav() {
        val wav = wavBytes(sampleRate = 16_000, channels = 1, bits = 16, samples = shortArrayOf(1, -2, 3))

        val out = WavReader().read(ByteArrayInputStream(wav))

        assertEquals(16_000, out.sampleRate)
        assertEquals(3, out.pcm.size)
        assertEquals((-2).toShort(), out.pcm[1])
    }

    @Test
    fun convertsPcm16Mono8kTo16k() {
        val wav = wavBytes(sampleRate = 8_000, channels = 1, bits = 16, samples = shortArrayOf(100, 200))

        val out = WavReader().read(ByteArrayInputStream(wav))

        assertEquals(16_000, out.sampleRate)
        assertEquals(4, out.pcm.size)
        assertEquals(100.toShort(), out.pcm.first())
        assertEquals(200.toShort(), out.pcm.last())
    }

    @Test
    fun convertsFloat32StereoWavToPcm16Mono16k() {
        val wav = floatWavBytes(
            sampleRate = 16_000,
            channels = 2,
            samples = floatArrayOf(
                -0.5f, 0.5f,
                0.25f, 0.25f,
            ),
        )

        val out = WavReader().read(ByteArrayInputStream(wav))

        assertEquals(16_000, out.sampleRate)
        assertEquals(2, out.pcm.size)
        assertEquals(0.toShort(), out.pcm[0])
        assertEquals(8192.toShort(), out.pcm[1])
    }

    private fun wavBytes(sampleRate: Int, channels: Int, bits: Int, samples: ShortArray): ByteArray {
        val dataSize = samples.size * 2
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1.toShort())
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * channels * bits / 8)
        buffer.putShort((channels * bits / 8).toShort())
        buffer.putShort(bits.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        samples.forEach { buffer.putShort(it) }
        return buffer.array()
    }

    private fun floatWavBytes(sampleRate: Int, channels: Int, samples: FloatArray): ByteArray {
        val bits = 32
        val dataSize = samples.size * 4
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(3.toShort())
        buffer.putShort(channels.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * channels * bits / 8)
        buffer.putShort((channels * bits / 8).toShort())
        buffer.putShort(bits.toShort())
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        samples.forEach { buffer.putFloat(it) }
        return buffer.array()
    }
}
