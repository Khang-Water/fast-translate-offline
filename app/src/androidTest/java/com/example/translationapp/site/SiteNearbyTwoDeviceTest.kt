package com.example.translationapp.site

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.translationapp.engine.Lang
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SiteNearbyTwoDeviceTest {
    @Test
    fun connectHostAndWorker() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val role = InstrumentationRegistry.getArguments().getString("role")
        assumeTrue("Requires two emulators and -e role host|worker", role == "host" || role == "worker")
        val context = instrumentation.targetContext
        val connected = CountDownLatch(1)
        var service: SiteSessionService? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as SiteSessionService.LocalBinder).service
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }

        SiteSessionService.start(context)
        assertTrue(context.bindService(Intent(context, SiteSessionService::class.java), connection, Context.BIND_AUTO_CREATE))
        try {
            assertTrue("Site service did not bind", connected.await(5, TimeUnit.SECONDS))
            val sessionService = requireNotNull(service)
            when (requireNotNull(role)) {
                "host" -> runHost(sessionService)
                "worker" -> runWorker(sessionService)
                else -> error("Unknown role: $role")
            }
        } finally {
            service?.let { onMain(it::stopSession) }
            context.unbindService(connection)
        }
    }

    private fun runHost(service: SiteSessionService) = runBlocking {
        onMain { service.startHost("Two-device test", "Host", Lang.EN) }
        awaitState(service) { it.advertising || it.error != null }.requireHealthy("host advertising")
        val pending = awaitState(service) { it.pendingConnections.isNotEmpty() || it.error != null }
            .requireHealthy("host authentication")
            .pendingConnections.first()
        println("HOST auth=${pending.authenticationDigits}")
        onMain { service.approveConnection(pending.endpointId, true) }
        val connected = awaitState(service) {
            (it.sessionId.isNotBlank() && it.peers.any(SitePeer::connected)) || it.error != null
        }
            .requireHealthy("host connection")
        println("HOST session=${connected.sessionId} connected=${connected.peers.joinToString { it.displayName }}")
        awaitState(service) {
            (it.activeFloor != null && it.activeFloor.holderId != it.localDeviceId) || it.error != null
        }.requireHealthy("automatic floor grant")
        val played = awaitState(service) {
            (it.latestTranscript == TEST_TEXT && it.latestTranslation.isNotBlank() && it.status == "Ready") ||
                it.error != null
        }.requireHealthy("host MT/TTS")
        println("HOST translated=${played.latestTranslation}")
        delay(2_000)
    }

    private fun runWorker(service: SiteSessionService) = runBlocking {
        onMain { service.startWorker("Worker", Lang.EN) }
        val discovered = awaitState(service) { it.discoveredSessions.isNotEmpty() || it.error != null }
            .requireHealthy("worker discovery")
            .discoveredSessions.first()
        println("WORKER discovered=${discovered.endpointName}")
        onMain { service.connect(discovered.endpointId) }
        val pending = awaitState(service) { it.pendingConnections.isNotEmpty() || it.error != null }
            .requireHealthy("worker authentication")
            .pendingConnections.first()
        println("WORKER auth=${pending.authenticationDigits}")
        onMain { service.approveConnection(pending.endpointId, true) }
        val connected = awaitState(service) {
            (it.sessionId.isNotBlank() && it.peers.any(SitePeer::connected)) || it.error != null
        }
            .requireHealthy("worker connection")
        println("WORKER session=${connected.sessionId} connected=${connected.peers.joinToString { it.displayName }}")
        onMain { service.requestFloor(Lang.VI) }
        awaitState(service) {
            it.activeFloor?.holderId == it.localDeviceId || it.error != null
        }.requireHealthy("floor grant")
        onMain { service.sendUtterance(Lang.VI, TEST_TEXT) }
        val acknowledged = awaitState(service) {
            it.acknowledgements.values.any { stages -> AckStage.PLAYED in stages.values } || it.error != null
        }.requireHealthy("played acknowledgement")
        println("WORKER acknowledgements=${acknowledged.acknowledgements}")
    }

    private suspend fun awaitState(
        service: SiteSessionService,
        predicate: (SiteUiState) -> Boolean,
    ): SiteUiState = withTimeout(45_000) { service.state.first(predicate) }

    private fun SiteUiState.requireHealthy(step: String): SiteUiState {
        check(error == null) { "$step failed: $error" }
        return this
    }

    private fun onMain(action: () -> Unit) =
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private companion object {
        const val TEST_TEXT = "Cẩn thận xe nâng phía trước"
    }
}
