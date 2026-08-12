package com.example.translationapp.site

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPhraseCatalogTest {
    @Test
    fun `unapproved catalog exposes no commands`() {
        val catalog = SafetyPhraseCatalog.parse("""{"version":1,"approvedBy":"","phrases":[]}""")
        assertFalse(catalog.isApproved)
        assertTrue(catalog.all().isEmpty())
    }

    @Test
    fun `approved catalog requires every language and audio`() {
        val catalog = SafetyPhraseCatalog.parse(
            """
            {
              "version": 1,
              "approvedBy": "Site safety owner",
              "phrases": [{
                "id": "STOP",
                "text": {"EN":"Stop now", "VI":"Dừng lại ngay", "ZH":"立即停止"},
                "audio": {"EN":"site/en.wav", "VI":"site/vi.wav", "ZH":"site/zh.wav"}
              }]
            }
            """.trimIndent(),
        )
        assertTrue(catalog.isApproved)
        assertNotNull(catalog.find("STOP"))
    }
}
