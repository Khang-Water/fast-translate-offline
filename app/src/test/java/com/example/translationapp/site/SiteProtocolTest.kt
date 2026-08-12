package com.example.translationapp.site

import com.example.translationapp.engine.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteProtocolTest {
    private val commonSession = "session"
    private val commonSender = "sender"
    private val now = 1_000L

    @Test
    fun `all messages round-trip`() {
        val messages = listOf(
            SiteMessage.Hello(commonSession, "1", commonSender, now, "Worker 1", Lang.VI, true),
            SiteMessage.FloorRequest(commonSession, "2", commonSender, now, Lang.EN),
            SiteMessage.FloorCancel(commonSession, "2b", commonSender, now, "2"),
            SiteMessage.FloorGrant(commonSession, "3", commonSender, now, "holder", "lease", 31_000),
            SiteMessage.FloorRelease(commonSession, "4", commonSender, now, "lease"),
            SiteMessage.Utterance(commonSession, "5", commonSender, now, Lang.VI, "Dừng máy"),
            SiteMessage.SafetyCommand(commonSession, "6", commonSender, now, "STOP", 31_000),
            SiteMessage.Ack(commonSession, "7", commonSender, now, "6", AckStage.UNDERSTOOD),
        )

        messages.forEach { assertEquals(it, SiteProtocol.decode(SiteProtocol.encode(it))) }
    }

    @Test
    fun `rejects oversized utterance`() {
        val message = SiteMessage.Utterance(
            commonSession, "id", commonSender, now, Lang.VI,
            "x".repeat(SiteProtocol.MAX_TEXT_CHARS + 1),
        )
        assertThrows(IllegalArgumentException::class.java) { SiteProtocol.encode(message) }
    }

    @Test
    fun `expiry applies only to leased or safety messages`() {
        val safety = SiteMessage.SafetyCommand(commonSession, "1", commonSender, now, "STOP", 2_000)
        val utterance = SiteMessage.Utterance(commonSession, "2", commonSender, now, Lang.VI, "hello")
        assertFalse(SiteProtocol.isExpired(safety, 1_999))
        assertTrue(SiteProtocol.isExpired(safety, 2_000))
        assertFalse(SiteProtocol.isExpired(utterance, Long.MAX_VALUE))
    }
}
