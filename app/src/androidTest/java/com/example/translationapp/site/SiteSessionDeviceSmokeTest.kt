package com.example.translationapp.site

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.translationapp.R
import com.example.translationapp.engine.Lang
import com.example.translationapp.ui.SiteSessionActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SiteSessionDeviceSmokeTest {
    @Test
    fun siteScreenInflates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, SiteSessionActivity::class.java)

        ActivityScenario.launch<SiteSessionActivity>(intent).use { scenario ->
            onView(withId(R.id.tvStatus)).check(matches(isDisplayed()))
            scenario.onActivity { activity ->
                listOf(
                    R.id.btnJoinSession,
                    R.id.btnHostSession,
                ).forEach { assertEquals(View.VISIBLE, activity.findViewById<View>(it).visibility) }
                listOf(R.id.btnPtt, R.id.btnSafety, R.id.btnTargetLang).forEach {
                    assertNotNull(activity.findViewById<View>(it))
                }
            }
        }
    }

    @Test
    fun hostStartsForegroundServiceAndNearbyAdvertising() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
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
            sessionService.startHost("Emulator site", "Host", Lang.VI)
            val state = runBlocking {
                withTimeout(10_000) { sessionService.state.first { it.advertising || it.error != null } }
            }
            assertTrue(state.error ?: "Nearby advertising did not start", state.advertising)
            sessionService.stopSession()
        } finally {
            context.unbindService(connection)
        }
    }
}
