package com.example.translationapp.site

import com.example.translationapp.engine.Lang

enum class SiteRole { NONE, HOST, WORKER }

fun AckStage.advance(incoming: AckStage): AckStage =
    if (incoming.ordinal > ordinal) incoming else this

class MessageDeduplicator(private val capacity: Int = 256) {
    init { require(capacity > 0) }
    private val ids = LinkedHashSet<String>()

    @Synchronized
    fun markIfNew(messageId: String): Boolean {
        if (!ids.add(messageId)) return false
        while (ids.size > capacity) ids.remove(ids.first())
        return true
    }

    @Synchronized
    fun clear() = ids.clear()
}

data class DiscoveredSession(
    val endpointId: String,
    val endpointName: String,
)

data class PendingSiteConnection(
    val endpointId: String,
    val endpointName: String,
    val authenticationDigits: String,
)

data class SitePeer(
    val endpointId: String,
    val deviceId: String = endpointId,
    val displayName: String,
    val targetLang: Lang = Lang.VI,
    val headsetConnected: Boolean = false,
    val connected: Boolean = true,
    val lastSeenMs: Long = System.currentTimeMillis(),
)

data class FloorRequestUi(
    val endpointId: String,
    val requestId: String,
    val displayName: String,
    val sourceLang: Lang,
)

data class ActiveFloor(
    val holderId: String,
    val leaseId: String,
    val expiresAtMs: Long,
) {
    fun isActive(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs < expiresAtMs
}

data class SafetyAlertUi(
    val messageId: String,
    val phraseId: String,
    val displayText: String,
    val expiresAtMs: Long,
)

data class SiteUiState(
    val role: SiteRole = SiteRole.NONE,
    val sessionId: String = "",
    val sessionName: String = "",
    val localDeviceId: String = "",
    val localDisplayName: String = "",
    val localTargetLang: Lang = Lang.VI,
    val status: String = "Idle",
    val advertising: Boolean = false,
    val discovering: Boolean = false,
    val discoveredSessions: List<DiscoveredSession> = emptyList(),
    val pendingConnections: List<PendingSiteConnection> = emptyList(),
    val peers: List<SitePeer> = emptyList(),
    val floorRequests: List<FloorRequestUi> = emptyList(),
    val activeFloor: ActiveFloor? = null,
    val floorRequestPending: Boolean = false,
    val modelsReady: Boolean = false,
    val acknowledgements: Map<String, Map<String, AckStage>> = emptyMap(),
    val activeSafetyCommandId: String? = null,
    val activeSafetyRecipients: Set<String> = emptySet(),
    val latestTranscript: String = "",
    val latestTranslation: String = "",
    val safetyAlert: SafetyAlertUi? = null,
    val error: String? = null,
)
