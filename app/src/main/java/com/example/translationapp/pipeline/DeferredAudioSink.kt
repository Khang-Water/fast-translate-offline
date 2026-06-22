package com.example.translationapp.pipeline

import com.example.translationapp.audio.PcmStreamPlayer

/**
 * AudioSink phát TRỄ cho push-to-talk: trong lúc người dùng GIỮ nút, MT+TTS chạy theo
 * từng ASR segment và đẩy PCM vào đây nhưng KHÔNG phát — chỉ buffer. Khi người dùng THẢ
 * nút, [release] mở cổng: phát ngay toàn bộ phần đã buffer, rồi các chunk tới sau (đuôi
 * synth còn dở) stream thẳng ra player. [finishPlayback] dừng track sau khi synth xong hết.
 *
 * Mọi trạng thái dưới 1 lock -> chunk đang synth (onChunk) không chen lên trước backlog
 * đã buffer khi release() đang drain (giữ đúng thứ tự audio). write của player chỉ enqueue
 * non-blocking nên giữ lock trong lúc write là rẻ.
 *
 * Gate phát bằng [isEnabled] (toggle tai nghe): tắt -> không phát (synth vẫn chạy để đo
 * metrics), buffer vẫn được dọn.
 */
class DeferredAudioSink(
    private val player: PcmStreamPlayer,
    private val isEnabled: () -> Boolean,
) : AudioSink {

    private val lock = Any()
    private val buffered = ArrayDeque<FloatArray>()
    private var sampleRate = 0
    private var released = false
    private var playerStarted = false
    private var currentSegmentCanceled = false

    override fun onStart(sampleRate: Int) {
        synchronized(lock) {
            if (this.sampleRate == 0 && sampleRate > 0) this.sampleRate = sampleRate
            currentSegmentCanceled = false
        }
    }

    override fun onChunk(pcm: FloatArray) {
        if (pcm.isEmpty()) return
        synchronized(lock) {
            if (currentSegmentCanceled) return
            if (released) {
                writeLocked(pcm)
            } else {
                // Copy: giữ vài giây, sherpa có thể tái dùng buffer giữa các callback.
                buffered.addLast(pcm.copyOf())
            }
        }
    }

    override fun onDone() {
        // Ranh giới synth từng segment. Vòng đời player theo cả lượt (release/finishPlayback),
        // nhưng sau khi đã release thì phải stop theo segment để mic có thể nghe lại sau TTS.
        synchronized(lock) {
            if (currentSegmentCanceled) {
                currentSegmentCanceled = false
                return
            }
            if (released && playerStarted) {
                player.stop()
                playerStarted = false
            }
        }
    }

    fun cancelCurrentSegment() {
        synchronized(lock) {
            currentSegmentCanceled = true
            buffered.clear()
            if (playerStarted) {
                player.stop()
                playerStarted = false
            }
        }
    }

    fun discardBuffered() {
        synchronized(lock) {
            buffered.clear()
            currentSegmentCanceled = true
        }
    }

    /** Thả nút: phát ngay phần đã buffer, chunk sau stream live. Idempotent trong 1 lượt. */
    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            while (buffered.isNotEmpty()) {
                writeLocked(buffered.removeFirst())
            }
        }
    }

    /** Hết synth: stop track (phát nốt buffer của track rồi dừng), giữ track để tái dùng. */
    fun finishPlayback() {
        synchronized(lock) {
            if (playerStarted) {
                player.stop()
                playerStarted = false
            }
        }
    }

    /** Reset trạng thái đầu mỗi lượt ghi. */
    fun reset() {
        synchronized(lock) {
            buffered.clear()
            sampleRate = 0
            released = false
            currentSegmentCanceled = false
        }
    }

    private fun writeLocked(pcm: FloatArray) {
        if (!isEnabled()) return
        if (!playerStarted) {
            if (sampleRate <= 0) return
            player.start(sampleRate)
            playerStarted = true
        }
        player.write(pcm)
    }
}
