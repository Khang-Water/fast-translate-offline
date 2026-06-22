package com.example.translationapp.engine

import ai.onnxruntime.OrtSession

/**
 * Single source of ORT [OrtSession.SessionOptions] for all Java-side ONNX consumers
 * (MT encoder/decoder, spoken-norm, CAPU restorer, semantic turn-detector).
 *
 * Why this exists — the 4GB-device OOM after several conversation turns:
 * ORT's per-session BFC arena ratchets to a high-water mark and never returns it to the OS.
 * The greedy no-KV MT decoder (and spoken-norm's decoder) re-feed a growing sequence over up to
 * 128 steps with a logits tensor of [1, T, vocab≈53k] (~27 MB/step). One long sentence mid-session
 * pushes every cached session's arena to a new high that is then pinned for the app's lifetime, so
 * the native floor climbs turn-over-turn until OOM. Default arena_extend_strategy=kNextPowerOfTwo
 * doubles the over-allocation.
 *
 * [lowMemory] disables the per-session CPU arena so activation memory returns to the OS after each
 * run instead of ratcheting. Tradeoff: a small per-run malloc cost (most visible on the MT decoder's
 * 128-step loop), accepted because the priority is bounding maximum RAM / stopping the crash.
 *
 * Note: Sherpa-ONNX ASR builds its sessions inside C++ and does not accept these Java options, so it
 * is out of scope here; those arenas are bounded by per-segment reset() instead.
 */
object OrtSessionOptionsFactory {
    fun lowMemory(intraOpThreads: Int = 2): OrtSession.SessionOptions =
        OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(intraOpThreads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Return activation memory to the OS after each run instead of pinning a per-session
            // high-water arena (the turn-over-turn ratchet that OOMs the 4GB device).
            setCPUArenaAllocator(false)
            // Dynamic decoder shapes can't benefit from memory-pattern pre-reservation; disabling
            // avoids pre-allocating for the largest seq length the session has ever seen.
            setMemoryPatternOptimization(false)
            // Belt-and-suspenders if a future build re-enables the arena.
            addConfigEntry("arena_extend_strategy", "kSameAsRequested")
        }
}
