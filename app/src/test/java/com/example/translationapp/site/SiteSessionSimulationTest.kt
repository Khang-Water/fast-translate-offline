package com.example.translationapp.site

import com.example.translationapp.engine.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteSessionSimulationTest {
    @Test
    fun `host and eight workers complete site workflow offline`() {
        val site = SiteSimulation()
        val languages = listOf(Lang.VI, Lang.EN, Lang.ZH, Lang.VI, Lang.EN, Lang.ZH, Lang.VI, Lang.EN)
        languages.forEachIndexed { index, language ->
            assertTrue(site.authenticate("worker-${index + 1}", "${1000 + index}", "${1000 + index}", language))
        }
        assertEquals(8, site.connectedWorkers.size)

        val grant = requireNotNull(site.requestFloor("worker-1", Lang.VI))
        assertEquals("worker-1", site.activeFloor?.holderId)
        assertEquals(8, site.broadcast(grant).size)

        val utterance = site.utterance("worker-1", Lang.VI, "Cẩn thận xe nâng phía trước")
        val recipients = site.relayWorkerUtterance("worker-1", utterance)
        assertEquals(setOf("host") + (2..8).map { "worker-$it" }, recipients)
        assertEquals(setOf(Lang.VI, Lang.EN, Lang.ZH), recipients.map(site::targetLanguage).toSet())
        assertFalse(site.deliver("worker-2", utterance))

        site.releaseFloor("worker-1")
        assertNull(site.activeFloor)

        site.disconnect("worker-8")
        val safety = site.sendSafety("STOP", expiresAtMs = 2_000)
        assertEquals((1..7).map { "worker-$it" }.toSet(), site.safetyRecipients)
        site.reconnect("worker-8")
        assertFalse("worker-8" in site.safetyRecipients)

        site.safetyRecipients.forEach { workerId ->
            site.ack(workerId, safety.messageId, AckStage.RECEIVED)
            site.ack(workerId, safety.messageId, AckStage.PLAYED)
            site.ack(workerId, safety.messageId, AckStage.RECEIVED)
            site.ack(workerId, safety.messageId, AckStage.UNDERSTOOD)
        }
        assertTrue(site.safetyAcknowledgedByAll(safety.messageId))

        val expired = safety.copy(messageId = "expired", expiresAtMs = 1_000)
        assertFalse(site.receiveSafety("worker-1", expired, nowMs = 1_000))
        assertEquals(0, site.safetyPlayCount("worker-1", expired.messageId))
    }

    @Test
    fun `smart lock grants FIFO and skips cancelled request`() {
        val site = SiteSimulation()
        listOf("worker-1", "worker-2", "worker-3").forEachIndexed { index, worker ->
            assertTrue(site.authenticate(worker, "$index", "$index", Lang.VI))
        }

        assertNotNull(site.requestFloor("worker-1", Lang.VI))
        assertNull(site.requestFloor("worker-2", Lang.VI))
        assertNull(site.requestFloor("worker-3", Lang.VI))
        assertEquals(listOf("worker-2", "worker-3"), site.waitingFloorHolders)

        val cancelledRequestId = site.cancelFloor("worker-2")
        assertNull(site.requestFloor("worker-2", Lang.VI))
        site.cancelFloor("worker-2", cancelledRequestId)
        assertEquals(listOf("worker-3", "worker-2"), site.waitingFloorHolders)
        val nextGrant = requireNotNull(site.releaseFloor("worker-1"))

        assertEquals("worker-3", nextGrant.holderId)
        assertEquals("worker-3", site.activeFloor?.holderId)
        assertEquals(listOf("worker-2"), site.waitingFloorHolders)
    }

    private class SiteSimulation {
        private data class Worker(
            val id: String,
            val targetLang: Lang,
            var connected: Boolean = true,
            val seen: MessageDeduplicator = MessageDeduplicator(),
            val safetyPlays: MutableMap<String, Int> = mutableMapOf(),
        )

        private val workers = linkedMapOf<String, Worker>()
        private val acknowledgements = mutableMapOf<String, MutableMap<String, AckStage>>()
        private val floorRequests = linkedMapOf<String, String>()
        private val hostSeen = MessageDeduplicator()
        private var nextMessageId = 0
        var activeFloor: ActiveFloor? = null
            private set
        var safetyRecipients: Set<String> = emptySet()
            private set

        val connectedWorkers: Set<String>
            get() = workers.values.filter(Worker::connected).map(Worker::id).toSet()

        val waitingFloorHolders: List<String>
            get() = floorRequests.keys.toList()

        fun authenticate(id: String, expectedDigits: String, enteredDigits: String, targetLang: Lang): Boolean {
            if (expectedDigits != enteredDigits || connectedWorkers.size >= 8) return false
            workers[id] = Worker(id, targetLang)
            return true
        }

        fun requestFloor(workerId: String, sourceLang: Lang): SiteMessage.FloorGrant? {
            require(workerId in connectedWorkers)
            val request = SiteMessage.FloorRequest(SESSION, id(), workerId, NOW, sourceLang)
            require(roundTrip(request) == request)
            if (activeFloor == null) return grantFloor(workerId)
            if (activeFloor?.holderId != workerId && workerId !in floorRequests) {
                floorRequests[workerId] = request.messageId
            }
            return null
        }

        fun cancelFloor(workerId: String): String {
            val requestId = requireNotNull(floorRequests[workerId])
            cancelFloor(workerId, requestId)
            return requestId
        }

        fun cancelFloor(workerId: String, requestId: String) {
            val cancel = SiteMessage.FloorCancel(SESSION, id(), workerId, NOW, requestId)
            require(roundTrip(cancel) == cancel)
            if (floorRequests[workerId] == requestId) floorRequests.remove(workerId)
        }

        private fun grantFloor(holder: String): SiteMessage.FloorGrant {
            return SiteMessage.FloorGrant(SESSION, id(), HOST, NOW, holder, "lease", NOW + 30_000).also {
                activeFloor = ActiveFloor(it.holderId, it.leaseId, it.expiresAtMs)
            }
        }

        fun utterance(workerId: String, language: Lang, text: String): SiteMessage.Utterance {
            require(activeFloor?.holderId == workerId)
            return SiteMessage.Utterance(SESSION, id(), workerId, NOW, language, text)
        }

        fun relayWorkerUtterance(sourceId: String, message: SiteMessage.Utterance): Set<String> {
            require(deliver(HOST, message))
            return setOf(HOST) + connectedWorkers.filter { it != sourceId && deliver(it, message) }
        }

        fun broadcast(message: SiteMessage): Set<String> =
            connectedWorkers.filter { deliver(it, message) }.toSet()

        fun deliver(recipientId: String, message: SiteMessage): Boolean {
            val decoded = roundTrip(message)
            if (recipientId == HOST) return hostSeen.markIfNew(decoded.messageId)
            val worker = workers.getValue(recipientId)
            return worker.connected && worker.seen.markIfNew(decoded.messageId)
        }

        fun targetLanguage(recipientId: String): Lang =
            if (recipientId == HOST) Lang.VI else workers.getValue(recipientId).targetLang

        fun releaseFloor(workerId: String): SiteMessage.FloorGrant? {
            require(activeFloor?.holderId == workerId)
            activeFloor = null
            val next = floorRequests.keys.firstOrNull() ?: return null
            floorRequests.remove(next)
            return grantFloor(next)
        }

        fun disconnect(workerId: String) {
            workers.getValue(workerId).connected = false
            if (activeFloor?.holderId == workerId) activeFloor = null
            floorRequests.remove(workerId)
        }

        fun reconnect(workerId: String) {
            workers.getValue(workerId).connected = true
        }

        fun sendSafety(phraseId: String, expiresAtMs: Long): SiteMessage.SafetyCommand =
            SiteMessage.SafetyCommand(SESSION, id(), HOST, NOW, phraseId, expiresAtMs).also {
                safetyRecipients = connectedWorkers
                acknowledgements[it.messageId] = mutableMapOf()
                safetyRecipients.forEach { workerId -> deliver(workerId, it) }
            }

        fun receiveSafety(workerId: String, message: SiteMessage.SafetyCommand, nowMs: Long): Boolean {
            if (SiteProtocol.isExpired(message, nowMs) || !deliver(workerId, message)) return false
            workers.getValue(workerId).safetyPlays.merge(message.messageId, 1, Int::plus)
            return true
        }

        fun safetyPlayCount(workerId: String, messageId: String): Int =
            workers.getValue(workerId).safetyPlays[messageId] ?: 0

        fun ack(workerId: String, messageId: String, stage: AckStage) {
            val workerAcks = acknowledgements.getValue(messageId)
            workerAcks[workerId] = workerAcks[workerId]?.advance(stage) ?: stage
        }

        fun safetyAcknowledgedByAll(messageId: String): Boolean =
            safetyRecipients.isNotEmpty() && safetyRecipients.all {
                acknowledgements[messageId]?.get(it) == AckStage.UNDERSTOOD
            }

        private fun id(): String = (++nextMessageId).toString()

        private fun roundTrip(message: SiteMessage): SiteMessage =
            SiteProtocol.decode(SiteProtocol.encode(message))

        private companion object {
            const val SESSION = "site-session"
            const val HOST = "host"
            const val NOW = 1_000L
        }
    }
}
