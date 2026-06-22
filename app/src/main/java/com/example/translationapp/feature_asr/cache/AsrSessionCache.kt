package com.example.translationapp.feature_asr.cache

import java.io.File

class AsrSessionCache(private val root: File) {
    fun newSession(): File {
        root.mkdirs()
        val dir = File(root, "session_${System.currentTimeMillis()}")
        dir.mkdirs()
        return dir
    }

    fun clearOldSessions(maxAgeMs: Long = ONE_DAY_MS) {
        val now = System.currentTimeMillis()
        root.listFiles()?.forEach { file ->
            if (now - file.lastModified() > maxAgeMs) {
                file.deleteRecursively()
            }
        }
    }

    private companion object {
        const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
    }
}
