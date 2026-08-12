package com.example.translationapp.site

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteModelsTest {
    @Test
    fun `ack stage never regresses`() {
        assertEquals(AckStage.PLAYED, AckStage.PLAYED.advance(AckStage.RECEIVED))
        assertEquals(AckStage.UNDERSTOOD, AckStage.PLAYED.advance(AckStage.UNDERSTOOD))
    }

    @Test
    fun `deduplicator evicts oldest at capacity`() {
        val seen = MessageDeduplicator(2)
        assertTrue(seen.markIfNew("a"))
        assertFalse(seen.markIfNew("a"))
        assertTrue(seen.markIfNew("b"))
        assertTrue(seen.markIfNew("c"))
        assertTrue(seen.markIfNew("a"))
    }

    @Test
    fun `floor expires at boundary`() {
        val floor = ActiveFloor("worker", "lease", 5_000)
        assertTrue(floor.isActive(4_999))
        assertFalse(floor.isActive(5_000))
    }
}
