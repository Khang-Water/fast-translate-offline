package com.example.translationapp.engine

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Test

class OrtSessionOptionsLifetimeTest {
    @Test
    fun productionCodeDoesNotCloseOptionsImmediatelyAfterSessionCreation() {
        val source = File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }

        assertFalse(
            "OrtSession.SessionOptions must outlive every session created from it",
            Regex("OrtSessionOptionsFactory\\.lowMemory\\([^)]*\\)\\.use").containsMatchIn(source),
        )
    }
}
