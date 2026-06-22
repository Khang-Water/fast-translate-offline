package com.example.translationapp.pipeline

import com.example.translationapp.audio.PcmStreamPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeferredAudioSinkTest {

    /** Player giả: ghi lại chuỗi sự kiện start/write/stop để kiểm chứng thứ tự + nội dung. */
    private class FakePlayer : PcmStreamPlayer {
        val events = mutableListOf<String>()
        override fun start(sampleRate: Int) { events.add("start:$sampleRate") }
        override fun write(chunk: FloatArray) { events.add("write:${chunk.joinToString(",")}") }
        override fun stop() { events.add("stop") }
        override fun isPlaying(): Boolean = false
    }

    @Test
    fun buffersDuringHoldThenFlushesInOrderOnRelease() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { true })

        sink.onStart(16000)
        sink.onChunk(floatArrayOf(1f))
        sink.onChunk(floatArrayOf(2f))
        // Trong lúc giữ nút: chưa phát gì.
        assertTrue(player.events.isEmpty())

        sink.release()
        // Thả nút: start 1 lần đúng sampleRate, phát đúng thứ tự FIFO.
        assertEquals(listOf("start:16000", "write:1.0", "write:2.0"), player.events)
    }

    @Test
    fun chunksAfterReleaseStreamLiveAfterBacklog() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { true })

        sink.onStart(22050)
        sink.onChunk(floatArrayOf(1f))   // buffered
        sink.release()                   // flush backlog
        sink.onChunk(floatArrayOf(2f))   // tail -> live
        sink.finishPlayback()

        assertEquals(
            listOf("start:22050", "write:1.0", "write:2.0", "stop"),
            player.events,
        )
    }

    @Test
    fun onDoneAfterReleaseStopsCurrentSegmentAndAllowsNextSegmentToStart() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { true })

        sink.onStart(16000)
        sink.release()
        sink.onChunk(floatArrayOf(1f))
        sink.onDone()
        sink.onStart(16000)
        sink.onChunk(floatArrayOf(2f))
        sink.onDone()

        assertEquals(
            listOf("start:16000", "write:1.0", "stop", "start:16000", "write:2.0", "stop"),
            player.events,
        )
    }

    @Test
    fun cancelCurrentSegmentDropsBufferedAndStreamingTail() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { true })

        sink.onStart(16000)
        sink.onChunk(floatArrayOf(1f))
        sink.cancelCurrentSegment()
        sink.release()
        sink.onChunk(floatArrayOf(2f))
        sink.onDone()
        sink.onStart(16000)
        sink.onChunk(floatArrayOf(3f))
        sink.onDone()

        assertEquals(listOf("start:16000", "write:3.0", "stop"), player.events)
    }

    @Test
    fun disabledGateProducesNoPlayback() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { false })

        sink.onStart(16000)
        sink.onChunk(floatArrayOf(1f))
        sink.release()
        sink.onChunk(floatArrayOf(2f))
        sink.finishPlayback()

        assertTrue(player.events.isEmpty())
    }

    @Test
    fun releaseWithNothingBufferedIsNoOp() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { true })

        // Im lặng: không onStart/onChunk -> sampleRate=0.
        sink.release()
        sink.finishPlayback()

        assertTrue(player.events.isEmpty())
    }

    @Test
    fun resetClearsBufferAndStateBetweenTurns() {
        val player = FakePlayer()
        val sink = DeferredAudioSink(player, isEnabled = { true })

        // Lượt 1.
        sink.onStart(16000)
        sink.onChunk(floatArrayOf(1f))
        sink.release()
        sink.finishPlayback()
        player.events.clear()

        // Lượt 2 sau reset: chunk lượt 1 không rò rỉ.
        sink.reset()
        sink.onStart(16000)
        sink.onChunk(floatArrayOf(9f))
        sink.release()
        sink.finishPlayback()

        assertEquals(listOf("start:16000", "write:9.0", "stop"), player.events)
    }
}
