package com.example.translationapp.engine

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Copies a bundled ONNX/model asset out to filesDir so ONNX Runtime can mmap it
 * from a real path, re-copying only when the asset bytes change.
 *
 * Extracted from OnnxTranslator's private helper so SpokenNormVi reuses the exact
 * same fingerprinted copy logic (size:sha256 .ver sidecar) instead of duplicating it.
 */
object OnnxAssets {
    fun ensureOnDisk(context: Context, dir: String, fileName: String): File {
        val destDir = File(context.filesDir, dir)
        if (!destDir.exists()) destDir.mkdirs()

        val destFile = File(destDir, fileName)
        // Re-exported models can keep the same byte size. Hash avoids stale filesDir assets.
        val assetPath = "$dir/$fileName"
        val fingerprint = assetFingerprint(context, assetPath)
        val ver = File(destDir, "$fileName.ver")
        val needCopy = !destFile.exists() ||
            ver.takeIf { it.exists() }?.readText() != fingerprint
        if (needCopy) {
            context.assets.open(assetPath).use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            }
            ver.writeText(fingerprint)
        }
        return destFile
    }

    private fun assetFingerprint(context: Context, assetPath: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = 0L
        context.assets.open(assetPath).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
                size += read
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return "$size:$hash"
    }
}
