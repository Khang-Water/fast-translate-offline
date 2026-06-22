package com.example.translationapp.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ArrayBlockingQueue

/**
 * Hợp đồng phát PCM stream tối thiểu (start/write/stop) — tách ra để [DeferredAudioSink]
 * có thể test bằng player giả mà không đụng AudioTrack thật.
 */
interface PcmStreamPlayer {
    fun start(sampleRate: Int)
    fun write(chunk: FloatArray)
    fun stop()
    fun isPlaying(): Boolean
}

/**
 * Phát PCM float mono kiểu STREAMING (MODE_STREAM) — PRODUCER/CONSUMER.
 *
 * write()/start()/stop() (thread synth/pipeline) chỉ ENQUEUE lệnh -> KHÔNG chặn synth
 * trên AudioTrack. 1 consumer thread (sống xuyên các lượt) lấy lệnh từ queue và là
 * thread DUY NHẤT đụng AudioTrack (create/flush/play/write/stop/release) -> không race.
 * write blocking (WRITE_BLOCKING) nằm trên consumer nên synth chạy tự do; segment sau
 * synth chồng lên playback segment trước.
 *
 * TÁI DÙNG 1 AudioTrack + 1 consumer xuyên các lượt. Bật PERFORMANCE_MODE_LOW_LATENCY.
 * onStart->start(sr); onChunk->write(); onDone->stop() (phát nốt, GIỮ track);
 * release() khi Activity huỷ.
 */
class StreamingAudioPlayer(
    private val onFarEnd: ((FloatArray, Int) -> Unit)? = null,
) : PcmStreamPlayer {

    private sealed interface Cmd
    private class Start(val sampleRate: Int) : Cmd
    private class Chunk(val pcm: FloatArray) : Cmd
    private object End : Cmd     // hết lượt: stop() (phát nốt buffer) nhưng GIỮ track
    private object Poison : Cmd  // tắt hẳn consumer + release track

    private val queue = ArrayBlockingQueue<Cmd>(QUEUE_CAPACITY)
    private val lock = Any()
    @Volatile private var consumer: Thread? = null
    @Volatile private var releasing = false

    // Chỉ consumer thread đụng 2 biến này.
    private var track: AudioTrack? = null
    private var trackSampleRate = 0
    @Volatile private var writtenFrames = 0L

    var started = false
        private set

    override fun isPlaying(): Boolean {
        val t = track
        return started || (t != null && t.playState == AudioTrack.PLAYSTATE_PLAYING)
    }

    override fun start(sampleRate: Int) {
        if (releasing) return
        ensureConsumer()
        started = true
        putQuiet(Start(sampleRate))
    }

    /** Enqueue 1 chunk; chặn PRODUCER nếu queue đầy (backpressure), không đụng AudioTrack. */
    override fun write(chunk: FloatArray) {
        if (chunk.isEmpty()) return
        putQuiet(Chunk(chunk))
    }

    /** Hết lượt: báo End; consumer phát nốt rồi stop track (giữ để tái dùng). */
    override fun stop() {
        started = false
        putQuiet(End)
    }

    fun interruptPlayback() {
        started = false
        queue.clear()
        val t = track
        runCatching { t?.pause() }
        runCatching { t?.flush() }
        runCatching { t?.stop() }
    }

    /** Giải phóng hẳn (Activity huỷ): dừng consumer + release track. Idempotent. */
    fun release() {
        synchronized(lock) {
            if (releasing) return
            releasing = true
        }
        putQuiet(Poison)
        val c = consumer
        c?.interrupt()
        runCatching { c?.join(500) }
        consumer = null
    }

    private fun ensureConsumer() {
        synchronized(lock) {
            if (consumer?.isAlive == true) return
            val th = Thread({ consumerLoop() }, "tts-audio-out").apply { isDaemon = true }
            consumer = th
            th.start()
        }
    }

    private fun consumerLoop() {
        try {
            while (true) {
                when (val cmd = queue.take()) {
                    is Start -> handleStart(cmd.sampleRate)
                    is Chunk -> runCatching {
                        onFarEnd?.invoke(cmd.pcm, trackSampleRate)
                        val written = track?.write(cmd.pcm, 0, cmd.pcm.size, AudioTrack.WRITE_BLOCKING) ?: 0
                        if (written > 0) writtenFrames += written
                    }
                        End -> drainThenStop()
                    Poison -> break
                }
            }
        } catch (_: InterruptedException) {
            // release() interrupt -> thoát
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
            track = null
        }
    }

    private fun drainThenStop() {
        val t = track ?: return
        try {
            val sampleRate = trackSampleRate
            if (sampleRate > 0 && t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                val deadlineMs = System.currentTimeMillis() + MAX_DRAIN_MS
                while (!Thread.currentThread().isInterrupted &&
                    t.playState == AudioTrack.PLAYSTATE_PLAYING &&
                    System.currentTimeMillis() < deadlineMs
                ) {
                    val bufferedFrames = (writtenFrames - t.playbackHeadPosition.toLong()).coerceAtLeast(0L)
                    if (bufferedFrames <= sampleRate / 100) break
                    val remainingMs = (bufferedFrames * 1_000L / sampleRate).coerceAtLeast(1L)
                    Thread.sleep(remainingMs.coerceAtMost(DRAIN_POLL_MS))
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            runCatching { t.stop() }
        }
    }

    private fun handleStart(sampleRate: Int) {
        val t = track
        if (t == null || trackSampleRate != sampleRate) {
            runCatching { t?.stop() }
            runCatching { t?.release() }
            track = createTrack(sampleRate)
            trackSampleRate = sampleRate
        }
        writtenFrames = 0L
        runCatching { track?.flush() }  // dọn dữ liệu tồn lượt trước (sau End -> STOPPED)
        runCatching { track?.play() }
    }

    fun estimatedOutputLatencyMs(): Int {
        val t = track ?: return OUTPUT_DEVICE_LATENCY_MS
        val sampleRate = trackSampleRate.takeIf { it > 0 } ?: return OUTPUT_DEVICE_LATENCY_MS
        val bufferedFrames = (writtenFrames - t.playbackHeadPosition.toLong()).coerceAtLeast(0L)
        val bufferedMs = (bufferedFrames * 1_000L / sampleRate).coerceAtMost(MAX_OUTPUT_LATENCY_MS.toLong())
        return (bufferedMs + OUTPUT_DEVICE_LATENCY_MS).toInt()
    }

    private fun putQuiet(cmd: Cmd) {
        // Sau release() consumer đã/đang thoát: put blocking trên queue đầy sẽ treo
        // producer (thread synth TTS) vĩnh viễn -> bỏ lệnh thay vì chặn.
        if (releasing && cmd !== Poison) return
        runCatching { queue.put(cmd) }
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        // min*2 an toàn (ít underrun). Hạ về min -> phát sớm hơn nhưng dễ giật; đo rồi chỉnh.
        val bufSize = if (min > 0) min * 2 else sampleRate * 4
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
    }

    private companion object {
        const val QUEUE_CAPACITY = 32
        const val OUTPUT_DEVICE_LATENCY_MS = 40
        const val MAX_OUTPUT_LATENCY_MS = 500
        const val DRAIN_POLL_MS = 20L
        const val MAX_DRAIN_MS = 30_000L
    }
}
