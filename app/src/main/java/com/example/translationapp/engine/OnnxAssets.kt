package com.example.translationapp.engine

import android.content.Context
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Copies a bundled ONNX/model asset out to filesDir so ONNX Runtime can mmap it
 * from a real path. One install/update token invalidates extracted files once, avoiding a
 * full SHA-256 read of every large model on every process start.
 */
object OnnxAssets {
    @Volatile private var cachedInstallToken: Long? = null

    fun ensureOnDisk(context: Context, dir: String, fileName: String): File {
        val destDir = File(context.filesDir, dir)
        check(destDir.isDirectory || destDir.mkdirs()) { "Cannot create model directory: $destDir" }

        val destFile = File(destDir, fileName)
        val assetPath = "$dir/$fileName"
        val ver = File(destDir, "$fileName.ver")
        val installToken = installToken(context)
        val marker = ver.takeIf(File::isFile)?.runCatching { readText() }?.getOrNull()
        if (!markerMatches(marker, installToken, destFile)) {
            val tmp = File(destDir, "$fileName.tmp")
            tmp.delete()
            val copiedBytes = try {
                context.assets.open(assetPath).use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (error: Throwable) {
                tmp.delete()
                throw error
            }
            check(copiedBytes > 0L) { "Empty model asset: $assetPath" }
            try {
                try {
                    Files.move(
                        tmp.toPath(),
                        destFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), destFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                tmp.delete()
            }
            ver.writeText("$installToken:$copiedBytes")
        }
        return destFile
    }

    private fun installToken(context: Context): Long = cachedInstallToken ?: synchronized(this) {
        cachedInstallToken ?: context.packageManager
            .getPackageInfo(context.packageName, 0)
            .lastUpdateTime
            .also { cachedInstallToken = it }
    }

    @androidx.annotation.VisibleForTesting
    internal fun markerMatches(marker: String?, installToken: Long, destFile: File): Boolean {
        if (!destFile.isFile) return false
        val separator = marker?.lastIndexOf(':') ?: return false
        if (separator <= 0) return false
        val markerToken = marker.substring(0, separator).toLongOrNull() ?: return false
        val markerSize = marker.substring(separator + 1).toLongOrNull() ?: return false
        return markerToken == installToken && markerSize > 0L && destFile.length() == markerSize
    }

    // ponytail: install update recopies every extracted model; add generated per-asset manifest
    // when one-time upgrade copy cost becomes measurable.
}
