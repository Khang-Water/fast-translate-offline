package com.example.translationapp.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/** Phát PCM float mono (kết quả TTS) qua AudioTrack. */
class AudioPlayer {

    fun play(pcm: FloatArray, sampleRate: Int) {
        if (pcm.isEmpty()) return
        val track = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            pcm.size * 4,
            AudioTrack.MODE_STATIC,
            AudioManager.AUDIO_SESSION_ID_GENERATE,
        )
        track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
        track.play()
        // Giải phóng sau khi phát xong (xấp xỉ độ dài audio).
        val durMs = (pcm.size * 1000L / sampleRate) + 200
        Thread {
            Thread.sleep(durMs)
            track.stop()
            track.release()
        }.start()
    }

    fun play(pcm: ShortArray, sampleRate: Int) {
        if (pcm.isEmpty()) return
        val track = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            pcm.size * 2,
            AudioTrack.MODE_STATIC,
            AudioManager.AUDIO_SESSION_ID_GENERATE,
        )
        track.write(pcm, 0, pcm.size)
        track.play()
        val durMs = (pcm.size * 1000L / sampleRate) + 200
        Thread {
            Thread.sleep(durMs)
            track.stop()
            track.release()
        }.start()
    }
}
