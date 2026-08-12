package com.example.translationapp.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceResourcePolicyTest {
    @Test
    fun threadBudgetDoesNotOversubscribeSmallDevices() {
        listOf(1, 2, 4, 6, 8).forEach { cpuCount ->
            val budget = InferenceThreadPolicy.forCpuCount(cpuCount)
            assertTrue(budget.asr >= 1 && budget.ort >= 1 && budget.tts >= 1)
            assertTrue(budget.asr + budget.ort + budget.tts <= maxOf(cpuCount, 3))
        }
    }

    @Test
    fun extractedAssetMarkerRequiresMatchingInstallAndFileSize() {
        val file = File.createTempFile("onnx-assets", ".bin")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(OnnxAssets.markerMatches("42:3", 42L, file))
            assertFalse(OnnxAssets.markerMatches("41:3", 42L, file))
            assertFalse(OnnxAssets.markerMatches("42:2", 42L, file))
            assertFalse(OnnxAssets.markerMatches("broken", 42L, file))
        } finally {
            file.delete()
        }
    }
}
