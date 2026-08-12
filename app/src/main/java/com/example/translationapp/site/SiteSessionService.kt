package com.example.translationapp.site

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.example.translationapp.R
import com.example.translationapp.audio.StreamingAudioPlayer
import com.example.translationapp.audio.WavReader
import com.example.translationapp.audio.isBluetoothHeadsetMicType
import com.example.translationapp.audio.isHeadsetMicInputType
import com.example.translationapp.engine.Lang
import com.example.translationapp.engine.OnnxTranslator
import com.example.translationapp.engine.TtsEngineSherpa
import com.example.translationapp.ui.SiteSessionActivity
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class SiteSessionService : Service() {
    inner class LocalBinder : Binder() {
        val service: SiteSessionService get() = this@SiteSessionService
    }

    private data class Inbound(val endpointId: String, val message: SiteMessage)

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(SiteUiState())
    val state: StateFlow<SiteUiState> = _state.asStateFlow()
    private val normalQueue = Channel<Inbound>(10, BufferOverflow.DROP_OLDEST)
    private val seenMessages = MessageDeduplicator()
    private val endpointNames = mutableMapOf<String, String>()
    private val pendingConnections = mutableMapOf<String, PendingSiteConnection>()
    private val peers = mutableMapOf<String, SitePeer>()
    private val discovered = mutableMapOf<String, DiscoveredSession>()
    private val floorRequests = mutableMapOf<String, FloorRequestUi>()
    private val messageSenders = mutableMapOf<String, String>()
    private val nearby: ConnectionsClient by lazy { Nearby.getConnectionsClient(this) }
    private val translatorDelegate = lazy { OnnxTranslator(applicationContext) }
    private val translator by translatorDelegate
    private val ttsDelegate = lazy { TtsEngineSherpa(applicationContext) }
    private val tts by ttsDelegate
    private val playerDelegate = lazy { StreamingAudioPlayer() }
    private val player by playerDelegate
    private val safetyCatalog by lazy { SafetyPhraseCatalog.load(applicationContext) }
    private var safetyRepeatJob: Job? = null
    private var warmUpJob: Job? = null
    private var warmedTargetLang: Lang? = null
    private var currentSafetySourceEndpoint: String? = null
    @Volatile private var safetyActive = false
    private var foregroundStarted = false
    private var lastHeadsetConnected: Boolean? = null
    private var activeRole = SiteRole.NONE
    private var localDisplayName = ""
    private var localTargetLang = Lang.VI
    private var pendingLocalFloorRequestId: String? = null
    private val localDeviceId by lazy {
        getSharedPreferences("site", MODE_PRIVATE).let { prefs ->
            prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
                prefs.edit { putString("device_id", it) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        scope.launch {
            for (inbound in normalQueue) processUtterance(inbound)
        }
        scope.launch {
            while (isActive) {
                expireFloor()
                delay(1_000)
            }
        }
        scope.launch {
            while (isActive) {
                val connected = isHeadsetMicAvailable()
                lastHeadsetConnected = connected
                sendHelloTo(peers.values.filter { it.connected }.map { it.endpointId })
                delay(5_000)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            startForeground(NOTIFICATION_ID, notification("Site session ready"))
            foregroundStarted = true
        }
        if (intent?.action == ACTION_STOP) {
            stopSession()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    fun startHost(sessionName: String, displayName: String, targetLang: Lang) {
        stopNearby()
        activeRole = SiteRole.HOST
        localDisplayName = displayName.trim().ifBlank { Build.MODEL }
        localTargetLang = targetLang
        val sessionId = UUID.randomUUID().toString()
        _state.value = SiteUiState(
            role = activeRole,
            sessionId = sessionId,
            sessionName = sessionName.trim().ifBlank { "Construction site" },
            localDeviceId = localDeviceId,
            localDisplayName = localDisplayName,
            localTargetLang = localTargetLang,
            status = "Starting host",
        )
        warmUpLocalPipeline(targetLang)
        setSessionActive(true)
        val options = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_STAR).build()
        nearby.startAdvertising(endpointName(), SERVICE_ID, connectionCallback, options)
            .addOnSuccessListener {
                _state.update { it.copy(advertising = true, status = "Hosting • ${it.sessionName}") }
                updateNotification()
            }
            .addOnFailureListener { fail("Cannot advertise", it) }
    }

    fun startWorker(displayName: String, targetLang: Lang) {
        stopNearby()
        activeRole = SiteRole.WORKER
        localDisplayName = displayName.trim().ifBlank { Build.MODEL }
        localTargetLang = targetLang
        _state.value = SiteUiState(
            role = activeRole,
            localDeviceId = localDeviceId,
            localDisplayName = localDisplayName,
            localTargetLang = localTargetLang,
            status = "Searching for site sessions",
            discovering = true,
        )
        warmUpLocalPipeline(targetLang)
        setSessionActive(true)
        val options = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_STAR).build()
        nearby.startDiscovery(SERVICE_ID, discoveryCallback, options)
            .addOnFailureListener { fail("Cannot discover", it) }
    }

    fun connect(endpointId: String) {
        val item = discovered[endpointId] ?: return
        nearby.requestConnection(localDisplayName, endpointId, connectionCallback)
            .addOnSuccessListener { _state.update { it.copy(status = "Authenticating ${item.endpointName}") } }
            .addOnFailureListener { fail("Connection request failed", it) }
    }

    fun approveConnection(endpointId: String, approve: Boolean) {
        pendingConnections.remove(endpointId)
        publishCollections()
        if (!approve) {
            nearby.rejectConnection(endpointId)
            return
        }
        if (activeRole == SiteRole.HOST && peers.values.count { it.connected } >= MAX_WORKERS) {
            nearby.rejectConnection(endpointId)
            fail("Session already has $MAX_WORKERS workers")
            return
        }
        nearby.acceptConnection(endpointId, payloadCallback)
    }

    fun requestFloor(sourceLang: Lang) {
        val current = _state.value
        if (current.role == SiteRole.HOST) {
            grantLocalFloor(sourceLang)
            return
        }
        if (current.activeFloor?.holderId == localDeviceId && current.activeFloor.isActive()) return
        if (current.floorRequestPending) return
        if (current.sessionId.isBlank()) return fail("Session handshake not ready")
        val host = peers.values.firstOrNull { it.connected }?.endpointId ?: return fail("Not connected to host")
        val requestId = id()
        pendingLocalFloorRequestId = requestId
        sendTo(
            listOf(host),
            SiteMessage.FloorRequest(
                current.sessionId, requestId, localDeviceId, now(), sourceLang,
            ),
        )
        _state.update { it.copy(floorRequestPending = true, status = "Floor requested") }
    }

    fun cancelFloorRequest() {
        val current = _state.value
        if (current.role != SiteRole.WORKER || !current.floorRequestPending) return
        val requestId = pendingLocalFloorRequestId
        val host = peers.values.firstOrNull { it.connected }?.endpointId
        if (host != null && requestId != null) {
            sendTo(
                listOf(host),
                SiteMessage.FloorCancel(current.sessionId, id(), localDeviceId, now(), requestId),
            )
        }
        pendingLocalFloorRequestId = null
        _state.update { it.copy(floorRequestPending = false, status = "Floor request cancelled") }
    }

    private fun grantFloor(endpointId: String) {
        if (activeRole != SiteRole.HOST) return
        val peer = peers[endpointId]?.takeIf { it.connected } ?: return
        val floor = ActiveFloor(peer.deviceId, id(), now() + FLOOR_LEASE_MS)
        floorRequests.remove(endpointId)
        _state.update { it.copy(activeFloor = floor, floorRequests = floorRequests.values.toList()) }
        broadcast(
            SiteMessage.FloorGrant(
                _state.value.sessionId, id(), localDeviceId, now(),
                floor.holderId, floor.leaseId, floor.expiresAtMs,
            ),
        )
    }

    fun grantLocalFloor(sourceLang: Lang) {
        if (activeRole != SiteRole.HOST) return
        if (_state.value.activeFloor?.isActive() == true) return
        val floor = ActiveFloor(localDeviceId, id(), now() + FLOOR_LEASE_MS)
        _state.update {
            it.copy(activeFloor = floor, floorRequestPending = false, status = "Host has floor • $sourceLang")
        }
        broadcast(
            SiteMessage.FloorGrant(
                _state.value.sessionId, id(), localDeviceId, now(),
                floor.holderId, floor.leaseId, floor.expiresAtMs,
            ),
        )
    }

    fun releaseFloor(expectedLeaseId: String? = null) {
        val floor = _state.value.activeFloor ?: return
        if (floor.holderId != localDeviceId || (expectedLeaseId != null && floor.leaseId != expectedLeaseId)) return
        val message = SiteMessage.FloorRelease(
            _state.value.sessionId, id(), localDeviceId, now(), floor.leaseId,
        )
        if (activeRole == SiteRole.HOST) broadcast(message) else sendTo(peers.keys.toList(), message)
        _state.update { it.copy(activeFloor = null, floorRequestPending = false, status = "Floor released") }
        if (activeRole == SiteRole.HOST) tryGrantNextFloor()
    }

    fun sendUtterance(sourceLang: Lang, sourceText: String) {
        val text = sourceText.trim()
        if (text.isEmpty()) return
        val floor = _state.value.activeFloor
        if (floor == null || !floor.isActive() || floor.holderId != localDeviceId) {
            return fail("Floor not granted")
        }
        val message = SiteMessage.Utterance(
            _state.value.sessionId, id(), localDeviceId, now(), sourceLang, text,
        )
        messageSenders[message.messageId] = localDeviceId
        if (activeRole == SiteRole.HOST) broadcast(message) else sendTo(peers.keys.toList(), message)
        _state.update { it.copy(latestTranscript = text, status = "Sent") }
    }

    fun sendSafety(phraseId: String) {
        if (activeRole != SiteRole.HOST) return fail("Only host can send safety commands")
        if (safetyCatalog.find(phraseId) == null) return fail("Safety catalog is not approved")
        val message = SiteMessage.SafetyCommand(
            _state.value.sessionId, id(), localDeviceId, now(), phraseId, now() + SAFETY_TTL_MS,
        )
        messageSenders[message.messageId] = localDeviceId
        val recipients = peers.values.filter { it.connected }.map { it.deviceId }.toSet()
        broadcast(message)
        _state.update {
            it.copy(
                acknowledgements = it.acknowledgements + (message.messageId to emptyMap()),
                activeSafetyCommandId = message.messageId,
                activeSafetyRecipients = recipients,
                status = "Safety command sent",
            )
        }
    }

    fun acknowledgeSafety() {
        val alert = _state.value.safetyAlert ?: return
        val endpoint = currentSafetySourceEndpoint ?: peers.keys.firstOrNull() ?: return
        sendAck(endpoint, alert.messageId, AckStage.UNDERSTOOD)
        safetyRepeatJob?.cancel()
        safetyRepeatJob = null
        safetyActive = false
        _state.update { it.copy(safetyAlert = null, status = "Safety command acknowledged") }
        getSystemService(NotificationManager::class.java).cancel(SAFETY_NOTIFICATION_ID)
    }

    fun updateTargetLanguage(lang: Lang) {
        if (activeRole != SiteRole.NONE) return
        localTargetLang = lang
        _state.update { it.copy(localTargetLang = lang) }
        sendHelloTo(peers.values.filter { it.connected }.map { it.endpointId })
    }

    fun stopSession() {
        stopNearby()
        safetyRepeatJob?.cancel()
        val activeWarmUp = warmUpJob
        activeWarmUp?.cancel()
        safetyActive = false
        if (playerDelegate.isInitialized()) player.interruptPlayback()
        activeRole = SiteRole.NONE
        _state.value = SiteUiState(localDeviceId = localDeviceId)
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        getSystemService(NotificationManager::class.java).cancel(SAFETY_NOTIFICATION_ID)
        setSessionActive(false)
        scope.launch {
            activeWarmUp?.join()
            warmUpJob = null
            releaseLocalPipeline()
            stopSelf()
        }
    }

    fun approvedSafetyPhrases(): List<SafetyPhrase> = safetyCatalog.all()

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            discovered[endpointId] = DiscoveredSession(endpointId, info.endpointName)
            publishCollections()
        }

        override fun onEndpointLost(endpointId: String) {
            discovered.remove(endpointId)
            publishCollections()
        }
    }

    private val connectionCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            endpointNames[endpointId] = info.endpointName
            pendingConnections[endpointId] = PendingSiteConnection(
                endpointId, info.endpointName, info.authenticationDigits,
            )
            publishCollections()
        }

        override fun onConnectionResult(endpointId: String, resolution: ConnectionResolution) {
            pendingConnections.remove(endpointId)
            if (resolution.status.statusCode != ConnectionsStatusCodes.STATUS_OK) {
                fail("Connection rejected: ${resolution.status.statusCode}")
                publishCollections()
                return
            }
            val name = endpointNames[endpointId] ?: "Worker"
            peers[endpointId] = SitePeer(endpointId, displayName = name)
            discovered.remove(endpointId)
            if (activeRole == SiteRole.WORKER) nearby.stopDiscovery()
            publishCollections()
            if (activeRole == SiteRole.HOST) sendHelloTo(listOf(endpointId))
            _state.update { it.copy(status = "Connected: $name") }
            updateNotification()
        }

        override fun onDisconnected(endpointId: String) {
            val peer = peers[endpointId]
            if (activeRole == SiteRole.WORKER) pendingLocalFloorRequestId = null
            if (activeRole == SiteRole.HOST && peer != null) {
                peers[endpointId] = peer.copy(connected = false, lastSeenMs = now())
            } else {
                peers.remove(endpointId)
            }
            floorRequests.remove(endpointId)
            val floor = _state.value.activeFloor
            _state.update {
                it.copy(
                    peers = peers.values.toList(),
                    floorRequests = floorRequests.values.toList(),
                    activeFloor = if (peer != null && floor?.holderId == peer.deviceId) null else floor,
                    floorRequestPending = if (activeRole == SiteRole.WORKER) false else it.floorRequestPending,
                    status = "Disconnected: ${peer?.displayName ?: endpointId}",
                )
            }
            if (activeRole == SiteRole.HOST && peer != null && floor?.holderId == peer.deviceId) {
                tryGrantNextFloor()
            }
            if (activeRole == SiteRole.WORKER) restartWorkerDiscovery()
            updateNotification()
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val message = runCatching { SiteProtocol.decode(bytes) }
                .getOrElse { return fail("Invalid message from $endpointId", it) }
            if (!seenMessages.markIfNew(message.messageId)) return
            handleMessage(endpointId, message)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) = Unit
    }

    private fun handleMessage(endpointId: String, message: SiteMessage) {
        val currentSession = _state.value.sessionId
        if (message !is SiteMessage.Hello && currentSession.isNotBlank() && message.sessionId != currentSession) return
        when (message) {
            is SiteMessage.Hello -> handleHello(endpointId, message)
            is SiteMessage.FloorRequest -> if (activeRole == SiteRole.HOST) {
                val peer = peers[endpointId]
                    ?.takeIf { it.connected && it.deviceId == message.senderId }
                    ?: return
                floorRequests[endpointId] = FloorRequestUi(
                    endpointId,
                    message.messageId,
                    peer.displayName,
                    message.sourceLang,
                )
                publishCollections()
                tryGrantNextFloor()
            }
            is SiteMessage.FloorCancel -> if (activeRole == SiteRole.HOST) {
                if (peers[endpointId]?.deviceId != message.senderId) return
                if (floorRequests[endpointId]?.requestId == message.requestId) floorRequests.remove(endpointId)
                publishCollections()
            }
            is SiteMessage.FloorGrant -> if (
                activeRole == SiteRole.WORKER &&
                peers[endpointId]?.connected == true &&
                peers[endpointId]?.deviceId == message.senderId &&
                !SiteProtocol.isExpired(message, now())
            ) {
                if (message.holderId == localDeviceId) pendingLocalFloorRequestId = null
                _state.update {
                    it.copy(
                        activeFloor = ActiveFloor(message.holderId, message.leaseId, message.expiresAtMs),
                        floorRequestPending = if (message.holderId == localDeviceId) false else it.floorRequestPending,
                        status = if (message.holderId == localDeviceId) "Floor granted" else "Another worker has floor",
                    )
                }
            }
            is SiteMessage.FloorRelease -> {
                val floor = _state.value.activeFloor ?: return
                val validSender = when (activeRole) {
                    SiteRole.HOST -> peers[endpointId]?.let {
                        it.connected && it.deviceId == message.senderId && it.deviceId == floor.holderId
                    } == true
                    SiteRole.WORKER -> peers[endpointId]?.connected == true
                    SiteRole.NONE -> false
                }
                if (!validSender || floor.leaseId != message.leaseId) return
                _state.update { it.copy(activeFloor = null, status = "Floor available") }
                if (activeRole == SiteRole.HOST) {
                    relayExcept(endpointId, message)
                    tryGrantNextFloor()
                }
            }
            is SiteMessage.Utterance -> {
                if (activeRole == SiteRole.HOST) {
                    val peer = peers[endpointId]
                    val floor = _state.value.activeFloor
                    if (
                        peer?.connected != true ||
                        peer.deviceId != message.senderId ||
                        floor?.isActive() != true ||
                        floor.holderId != peer.deviceId
                    ) {
                        Log.w(TAG, "Ignored utterance outside active floor from $endpointId")
                        return
                    }
                }
                messageSenders[message.messageId] = message.senderId
                if (activeRole == SiteRole.HOST) relayExcept(endpointId, message)
                sendAck(endpointId, message.messageId, AckStage.RECEIVED)
                normalQueue.trySend(Inbound(endpointId, message))
            }
            is SiteMessage.SafetyCommand -> {
                if (activeRole == SiteRole.HOST || SiteProtocol.isExpired(message, now())) return
                currentSafetySourceEndpoint = endpointId
                sendAck(endpointId, message.messageId, AckStage.RECEIVED)
                startSafetyAlert(endpointId, message)
            }
            is SiteMessage.Ack -> handleAck(endpointId, message)
        }
    }

    private fun handleHello(endpointId: String, message: SiteMessage.Hello) {
        if (activeRole == SiteRole.WORKER && _state.value.sessionId.isBlank()) {
            _state.update { it.copy(sessionId = message.sessionId, sessionName = endpointNames[endpointId].orEmpty()) }
        }
        if (_state.value.sessionId != message.sessionId) return
        peers.entries.removeAll { (knownEndpoint, peer) ->
            knownEndpoint != endpointId && peer.deviceId == message.senderId
        }
        peers[endpointId] = SitePeer(
            endpointId = endpointId,
            deviceId = message.senderId,
            displayName = message.displayName,
            targetLang = message.targetLang,
            headsetConnected = message.headsetConnected,
        )
        publishCollections()
        if (activeRole == SiteRole.WORKER) sendHelloTo(listOf(endpointId))
    }

    private suspend fun processUtterance(inbound: Inbound) {
        val message = inbound.message as? SiteMessage.Utterance ?: return
        warmUpJob?.join()
        if (!_state.value.modelsReady) {
            fail(getString(R.string.site_model_warmup_failed))
            return
        }
        while (safetyActive) delay(100)
        val output = runCatching {
            if (message.sourceLang == localTargetLang) message.sourceText
            else translator.translate(message.sourceText, message.sourceLang, localTargetLang).text
        }.getOrElse {
            fail("Translation failed", it)
            return
        }
        _state.update { it.copy(latestTranscript = message.sourceText, latestTranslation = output, status = "Playing") }
        val metrics = runCatching {
            tts.synthesizeStreaming(output, localTargetLang) { samples, sampleRate ->
                if (safetyActive) return@synthesizeStreaming
                if (!player.started) player.start(sampleRate)
                player.write(samples)
            }
        }.getOrElse {
            player.stop()
            fail("TTS failed", it)
            return
        }
        player.stop()
        if (safetyActive) return
        delay(metrics.audioMs + player.estimatedOutputLatencyMs())
        sendAck(inbound.endpointId, message.messageId, AckStage.PLAYED)
        _state.update { it.copy(status = "Ready") }
    }

    private fun startSafetyAlert(endpointId: String, message: SiteMessage.SafetyCommand) {
        val phrase = safetyCatalog.find(message.phraseId) ?: return fail("Unknown or unapproved safety phrase")
        safetyActive = true
        val display = phrase.textByLanguage[localTargetLang].orEmpty()
        _state.update {
            it.copy(
                safetyAlert = SafetyAlertUi(message.messageId, message.phraseId, display, message.expiresAtMs),
                status = "SAFETY ALERT",
            )
        }
        showSafetyNotification(display)
        vibrateSafety()
        player.interruptPlayback()
        safetyRepeatJob?.cancel()
        safetyRepeatJob = scope.launch {
            while (isActive && now() < message.expiresAtMs && _state.value.safetyAlert?.messageId == message.messageId) {
                playSafetyPhrase(phrase)
                sendAck(endpointId, message.messageId, AckStage.PLAYED)
                delay(SAFETY_REPEAT_MS)
            }
            if (now() >= message.expiresAtMs) {
                safetyActive = false
                _state.update { it.copy(safetyAlert = null, status = "Safety alert expired") }
                getSystemService(NotificationManager::class.java).cancel(SAFETY_NOTIFICATION_ID)
            }
        }
    }

    private suspend fun playSafetyPhrase(phrase: SafetyPhrase) {
        val asset = phrase.audioAssetByLanguage[localTargetLang].orEmpty()
        val wav = runCatching { assets.open(asset).use { WavReader().read(it) } }
            .getOrElse { return fail("Approved safety audio missing", it) }
        val floatPcm = FloatArray(wav.pcm.size) { wav.pcm[it] / 32768f }
        player.start(wav.sampleRate)
        player.write(floatPcm)
        player.stop()
        delay(floatPcm.size * 1000L / wav.sampleRate + player.estimatedOutputLatencyMs())
    }

    private fun handleAck(endpointId: String, ack: SiteMessage.Ack) {
        val current = _state.value.acknowledgements[ack.originalMessageId].orEmpty()
        val previous = current[ack.senderId]
        val stage = previous?.advance(ack.stage) ?: ack.stage
        _state.update {
            it.copy(
                acknowledgements = it.acknowledgements +
                    (ack.originalMessageId to (current + (ack.senderId to stage))),
            )
        }
        val updated = _state.value
        if (updated.activeSafetyCommandId == ack.originalMessageId &&
            updated.activeSafetyRecipients.isNotEmpty() &&
            updated.activeSafetyRecipients.all {
                updated.acknowledgements[ack.originalMessageId]?.get(it) == AckStage.UNDERSTOOD
            }
        ) {
            _state.update { it.copy(status = "Safety command acknowledged by all workers") }
        }
        if (activeRole == SiteRole.HOST) {
            val originalSender = messageSenders[ack.originalMessageId]
            val target = peers.values.firstOrNull { it.deviceId == originalSender }?.endpointId
            if (target != null && target != endpointId) sendTo(listOf(target), ack)
        }
    }

    private fun sendAck(endpointId: String, originalMessageId: String, stage: AckStage) {
        sendTo(
            listOf(endpointId),
            SiteMessage.Ack(
                _state.value.sessionId, id(), localDeviceId, now(), originalMessageId, stage,
            ),
        )
    }

    private fun sendHelloTo(endpoints: List<String>) {
        if (endpoints.isEmpty() || _state.value.sessionId.isBlank()) return
        sendTo(
            endpoints,
            SiteMessage.Hello(
                _state.value.sessionId, id(), localDeviceId, now(),
                localDisplayName, localTargetLang, isHeadsetMicAvailable(),
            ),
        )
    }

    private fun broadcast(message: SiteMessage) =
        sendTo(peers.values.filter { it.connected }.map { it.endpointId }, message)

    private fun relayExcept(sourceEndpoint: String, message: SiteMessage) =
        sendTo(peers.values.filter { it.connected && it.endpointId != sourceEndpoint }.map { it.endpointId }, message)

    private fun sendTo(endpoints: List<String>, message: SiteMessage) {
        if (endpoints.isEmpty()) return
        val payload = runCatching { Payload.fromBytes(SiteProtocol.encode(message)) }
            .getOrElse { return fail("Cannot encode site message", it) }
        nearby.sendPayload(endpoints, payload).addOnFailureListener { fail("Send failed", it) }
    }

    private fun expireFloor() {
        val floor = _state.value.activeFloor ?: return
        if (!floor.isActive()) {
            _state.update {
                it.copy(
                    activeFloor = null,
                    floorRequestPending = if (floor.holderId == localDeviceId) false else it.floorRequestPending,
                    status = "Floor expired",
                )
            }
            if (activeRole == SiteRole.HOST) tryGrantNextFloor()
        }
    }

    private fun tryGrantNextFloor() {
        if (activeRole != SiteRole.HOST || _state.value.activeFloor?.isActive() == true) return
        while (floorRequests.isNotEmpty()) {
            val endpointId = floorRequests.keys.first()
            if (peers[endpointId]?.connected == true) {
                grantFloor(endpointId)
                return
            }
            floorRequests.remove(endpointId)
        }
        publishCollections()
    }

    private fun warmUpLocalPipeline(lang: Lang) {
        if (warmedTargetLang == lang && isLocalPipelineReady(lang)) {
            _state.update { it.copy(modelsReady = true, error = null) }
            return
        }
        if (warmUpJob?.isActive == true) return
        _state.update { it.copy(modelsReady = false, error = null) }
        warmUpJob = scope.launch {
            val start = System.nanoTime()
            val result = runCatching {
                currentCoroutineContext().ensureActive()
                check(tts.canWarmUp(lang)) { "Missing TTS assets for $lang" }
                tts.warmUp(lang)
                currentCoroutineContext().ensureActive()
                check(tts.isWarmedUp(lang)) { "TTS $lang did not become ready" }
                Lang.entries.filter { it != lang }.forEach { source ->
                    currentCoroutineContext().ensureActive()
                    check(translator.canWarmUp(source, lang)) { "Missing MT assets for $source->$lang" }
                    translator.warmUp(source, lang)
                    currentCoroutineContext().ensureActive()
                    check(translator.isWarmedUp(source, lang)) { "MT $source->$lang did not become ready" }
                }
                player.start(tts.sampleRate(lang))
                player.stop()
                warmedTargetLang = lang
            }.onFailure {
                if (it is CancellationException) throw it
                warmedTargetLang = null
                Log.w(TAG, "Site model warm-up failed for $lang", it)
            }
            Log.i(TAG, "Site model warm-up lang=$lang took ${(System.nanoTime() - start) / 1_000_000}ms")
            _state.update {
                if (result.isSuccess) it.copy(modelsReady = true, error = null)
                else it.copy(modelsReady = false, error = getString(R.string.site_model_warmup_failed))
            }
        }
    }

    private fun isLocalPipelineReady(lang: Lang): Boolean =
        tts.isWarmedUp(lang) &&
            Lang.entries.filter { it != lang }.all { translator.isWarmedUp(it, lang) }

    private fun releaseLocalPipeline() {
        if (playerDelegate.isInitialized()) player.release()
        if (ttsDelegate.isInitialized()) tts.releaseAll()
        if (translatorDelegate.isInitialized()) translator.close()
        warmedTargetLang = null
    }

    private fun publishCollections() {
        _state.update {
            it.copy(
                discoveredSessions = discovered.values.toList(),
                pendingConnections = pendingConnections.values.toList(),
                peers = peers.values.toList(),
                floorRequests = floorRequests.values.toList(),
            )
        }
    }

    private fun stopNearby() {
        nearby.stopAdvertising()
        nearby.stopDiscovery()
        nearby.stopAllEndpoints()
        endpointNames.clear()
        pendingConnections.clear()
        peers.clear()
        discovered.clear()
        floorRequests.clear()
        pendingLocalFloorRequestId = null
        messageSenders.clear()
        seenMessages.clear()
    }

    private fun restartWorkerDiscovery() {
        if (activeRole != SiteRole.WORKER) return
        val options = DiscoveryOptions.Builder().setStrategy(Strategy.P2P_STAR).build()
        nearby.startDiscovery(SERVICE_ID, discoveryCallback, options)
            .addOnSuccessListener { _state.update { it.copy(discovering = true, status = "Reconnecting") } }
            .addOnFailureListener { fail("Reconnect discovery failed", it) }
    }

    private fun setSessionActive(active: Boolean) {
        getSharedPreferences("site", MODE_PRIVATE).edit { putBoolean("session_active", active) }
    }

    private fun endpointName(): String = "${_state.value.sessionName.take(24)} • ${localDisplayName.take(24)}"

    private fun isHeadsetMicAvailable(): Boolean {
        val manager = getSystemService(AudioManager::class.java) ?: return false
        return runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS).any {
                it.isSource && isHeadsetMicInputType(it.type)
            } || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                manager.availableCommunicationDevices.any { isBluetoothHeadsetMicType(it.type) })
        }.getOrDefault(false)
    }

    private fun fail(message: String, error: Throwable? = null) {
        Log.e(TAG, message, error)
        _state.update { it.copy(error = error?.message?.let { detail -> "$message: $detail" } ?: message, status = message) }
    }

    private fun now(): Long = System.currentTimeMillis()
    private fun id(): String = UUID.randomUUID().toString()

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).apply {
            createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.site_title), NotificationManager.IMPORTANCE_LOW),
            )
            createNotificationChannel(
                NotificationChannel(SAFETY_CHANNEL_ID, getString(R.string.site_safety), NotificationManager.IMPORTANCE_HIGH).apply {
                    enableVibration(true)
                },
            )
        }
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
        .setContentTitle(getString(R.string.site_title))
        .setContentText(text)
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, SiteSessionActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .addAction(
            0,
            getString(R.string.site_stop),
            PendingIntent.getService(
                this, 1, Intent(this, SiteSessionService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private fun updateNotification() {
        if (!foregroundStarted) return
        val text = if (activeRole == SiteRole.NONE) "Site session ready"
        else "${_state.value.sessionName} • ${peers.values.count { it.connected }} connected"
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun showSafetyNotification(text: String) {
        val intent = PendingIntent.getActivity(
            this, 2, Intent(this, SiteSessionActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, SAFETY_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setColor(ContextCompat.getColor(this, R.color.safety_red))
            .setContentTitle(getString(R.string.site_safety))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(false)
            .setOngoing(true)
            .setContentIntent(intent)
            .setFullScreenIntent(intent, true)
            .build()
        getSystemService(NotificationManager::class.java).notify(SAFETY_NOTIFICATION_ID, notification)
    }

    private fun vibrateSafety() {
        val vibrator = getSystemService(Vibrator::class.java) ?: return
        val pattern = longArrayOf(0, 500, 250, 500, 250, 1_000)
        vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    override fun onDestroy() {
        stopNearby()
        safetyRepeatJob?.cancel()
        val activeWarmUp = warmUpJob
        activeWarmUp?.cancel()
        scope.coroutineContext[Job]?.cancel()
        SITE_CLEANUP_SCOPE.launch {
            activeWarmUp?.join()
            releaseLocalPipeline()
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SiteSession"
        private const val SERVICE_ID = "com.example.translationapp.site.v1"
        private const val CHANNEL_ID = "site_session"
        private const val SAFETY_CHANNEL_ID = "site_safety"
        private const val NOTIFICATION_ID = 41
        private const val SAFETY_NOTIFICATION_ID = 42
        private const val ACTION_STOP = "com.example.translationapp.site.STOP"
        private val SITE_CLEANUP_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val MAX_WORKERS = 8
        private const val FLOOR_LEASE_MS = 30_000L
        private const val SAFETY_TTL_MS = 30_000L
        private const val SAFETY_REPEAT_MS = 10_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, SiteSessionService::class.java))
        }
    }
}
