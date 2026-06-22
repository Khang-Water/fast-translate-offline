package com.example.translationapp.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log

class AudioRecorder(
    private val context: Context? = null,
    val sampleRate: Int = 16000,
) {

    private var record: AudioRecord? = null
    @Volatile private var recording = false

    private val minBuf: Int = AudioRecord.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    ).also { size ->
        require(size > 0) { "AudioRecord buffer is not supported for ${sampleRate}Hz: $size" }
    }.coerceAtLeast(sampleRate)

    private val readChunkSamples: Int = (sampleRate / 20).coerceAtLeast(320)

    /**
     * Build the AudioRecord (buffer alloc + input-device query). Expensive part, safe to call
     * off the UI thread ahead of time. Does NOT start the mic, so the privacy indicator stays off.
     * Idempotent: reuses the existing AudioRecord across turns instead of rebuilding per press.
     */
    @SuppressLint("MissingPermission")
    fun prepare() {
        if (record != null) return

        val preferredInput = preferredInputDevice()
        val audioRecord = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf * 2)
            .build()

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            error("AudioRecord init failed")
        }
        if (preferredInput != null) {
            val accepted = audioRecord.setPreferredDevice(preferredInput)
            Log.i("AudioRecorder", "setPreferredDevice ${preferredInput.describe()} accepted=$accepted")
        }
        record = audioRecord
    }

    /**
     * Mark recording intent on the UI thread at button-down. The read loop is gated on this flag,
     * so a fast button-up ([requestStop]) wins the race even if [start] is still running on a
     * background thread. Call before launching the background [start].
     */
    fun arm() {
        recording = true
    }

    /** Start the mic. Cheap once [prepare] has run; safe to call off the UI thread. */
    @SuppressLint("MissingPermission")
    fun start() {
        prepare()
        val audioRecord = record ?: error("AudioRecord not prepared")
        runCatching { audioRecord.startRecording() }
            .onFailure {
                recording = false
                throw it
            }
        val routed = audioRecord.routedDevice
        Log.i("AudioRecorder", "recording sampleRate=$sampleRate route=${routed?.describe() ?: "default"}")
    }

    fun requestStop() {
        recording = false
    }

    /** Release native resources. Call from the owner's onDestroy. */
    fun release() {
        recording = false
        record?.run {
            runCatching {
                if (recordingState == AudioRecord.RECORDSTATE_RECORDING) stop()
            }.onFailure { Log.w("AudioRecorder", "stop failed", it) }
            release()
        }
        record = null
    }

    fun readUntilStopped(): ShortArray {
        return readUntilStopped(onChunk = null, collectFinalAudio = true)
    }

    fun readUntilStopped(onChunk: ((ShortArray) -> Unit)?): ShortArray =
        readUntilStopped(onChunk = onChunk, collectFinalAudio = true)

    fun readUntilStopped(
        onChunk: ((ShortArray) -> Unit)?,
        collectFinalAudio: Boolean,
    ): ShortArray {
        val out = ArrayList<Short>(sampleRate * 5)
        val chunk = ShortArray(readChunkSamples)
        val r = record
        try {
            var drainReadsRemaining = STOP_DRAIN_READS_AFTER_REQUEST_STOP
            while (r != null && (recording || drainReadsRemaining > 0)) {
                val n = r.read(chunk, 0, chunk.size)
                if (n > 0) {
                    val copy = chunk.copyOf(n)
                    if (collectFinalAudio) {
                        for (sample in copy) out.add(sample)
                    }
                    onChunk?.invoke(copy)
                } else if (n < 0) {
                    Log.e("AudioRecorder", "read failed code=$n")
                    break
                }
                if (!recording) drainReadsRemaining -= 1
            }
        } finally {
            // Stop the mic but keep the AudioRecord allocated so the next turn reuses it
            // (no rebuild, no device re-query). release() handles teardown at onDestroy.
            recording = false
            r?.run {
                runCatching {
                    if (recordingState == AudioRecord.RECORDSTATE_RECORDING) stop()
                }.onFailure { Log.w("AudioRecorder", "stop failed", it) }
            }
        }
        Log.d("AudioRecorder", "captured ${out.size} samples")
        return out.toShortArray()
    }

    private companion object {
        // Drain a small tail after button release so final phonemes are not clipped.
        // readChunkSamples is 50 ms at 16 kHz, so 4 reads adds at most about 200 ms.
        const val STOP_DRAIN_READS_AFTER_REQUEST_STOP = 4
    }

    private fun preferredInputDevice(): AudioDeviceInfo? {
        val manager = context?.getSystemService(AudioManager::class.java) ?: return null
        val inputs = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.isSource }
        val preferred = inputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        Log.i(
            "AudioRecorder",
            "availableInputs=${inputs.joinToString { it.describe() }} preferred=${preferred?.describe()}",
        )
        return preferred
    }

    private fun AudioDeviceInfo.describe(): String = "$type:${productName ?: "unknown"}"
}
