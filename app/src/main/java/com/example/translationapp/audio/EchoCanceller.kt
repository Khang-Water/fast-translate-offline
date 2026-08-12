package com.example.translationapp.audio

import android.util.Log

/**
 * Runtime-gated facade for software echo cancellation.
 *
 * Current repo slice wires the real-time audio paths and keeps the native backend optional. If
 * libaec.so is not packaged, start() disables AEC and callers must keep the old frame-drop path.
 */
class EchoCanceller(
    private val sampleRate: Int = 16_000,
    private val channels: Int = 1,
) {
    private val lock = Any()

    @Volatile private var enabled = false
    @Volatile private var nativeReady = false
    @Volatile private var farEndActiveUntilMs = 0L

    private var handle: Long = 0L

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) release()
    }

    fun start() {
        if (!enabled) return
        synchronized(lock) {
            if (handle != 0L) return
            val created = runCatching { Native.nativeCreate(sampleRate, channels) }
                .onFailure { err ->
                    Log.w(TAG, "Software AEC unavailable; falling back to playback gate", err)
                }
                .getOrDefault(0L)
            handle = created
            nativeReady = created != 0L
        }
    }

    fun release() {
        val toDestroy: Long
        synchronized(lock) {
            toDestroy = handle
            handle = 0L
            nativeReady = false
            farEndActiveUntilMs = 0L
        }
        if (toDestroy != 0L) {
            runCatching { Native.nativeDestroy(toDestroy) }
        }
    }

    fun clearFarEnd() {
        farEndActiveUntilMs = 0L
        if (!enabled || !nativeReady) return
        synchronized(lock) {
            val h = handle
            if (h != 0L) Native.nativeClearFarEnd(h)
        }
    }

    fun onFarEnd(pcm: FloatArray, srcSampleRate: Int) {
        if (!enabled || !nativeReady || pcm.isEmpty()) return
        synchronized(lock) {
            val h = handle
            if (h == 0L) return
            Native.nativeProcessReverse(h, pcm, srcSampleRate)
            farEndActiveUntilMs = System.currentTimeMillis() + FAR_END_ACTIVE_HANGOVER_MS
        }
    }

    fun setStreamDelayMs(delayMs: Int) {
        if (!enabled || !nativeReady) return
        synchronized(lock) {
            val h = handle
            if (h != 0L) Native.nativeSetStreamDelayMs(h, delayMs.coerceIn(0, MAX_STREAM_DELAY_MS))
        }
    }

    fun process(near: ShortArray, sampleRate: Int): ShortArray {
        if (!isActive() || near.isEmpty()) return near
        return synchronized(lock) {
            val h = handle
            if (h == 0L) {
                near
            } else {
                Native.nativeProcessCapture(h, near, sampleRate)
                near
            }
        }
    }

    fun isActive(): Boolean =
        enabled && nativeReady && System.currentTimeMillis() <= farEndActiveUntilMs

    fun isAvailable(): Boolean = enabled && nativeReady

    private object Native {
        init {
            System.loadLibrary("aec")
        }

        external fun nativeCreate(sampleRate: Int, channels: Int): Long
        external fun nativeProcessReverse(handle: Long, pcm: FloatArray, sampleRate: Int)
        external fun nativeProcessCapture(handle: Long, pcm: ShortArray, sampleRate: Int)
        external fun nativeSetStreamDelayMs(handle: Long, delayMs: Int)
        external fun nativeClearFarEnd(handle: Long)
        external fun nativeDestroy(handle: Long)
    }

    private companion object {
        const val TAG = "EchoCanceller"
        const val FAR_END_ACTIVE_HANGOVER_MS = 250L
        const val MAX_STREAM_DELAY_MS = 500
    }
}
