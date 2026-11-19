// EH-2526 Phase 8.5: the live gateway against the real Airship library on a device, before any
// `takeOff` (decision 8, second half). No Airship config, no credentials, no network: the test APK
// never calls `takeOff`, so Airship must stay grounded and the adapter must never touch it.
package com.eventhubhq.adapters.airship

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import com.eventhubhq.core.port.PlaceKey
import com.eventhubhq.core.port.Transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class BeforeTakeOffSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private val place = Place(PlaceKey(appId = "smoke", placeId = "1"), slug = "gate", name = "Gate", partnerName = null)

    @Test
    fun s01_liveGatewayIsNotReadyAndHoldsTheCallback() {
        val gateway = LiveAirshipGateway()
        val fired = CountDownLatch(1)
        instrumentation.runOnMainSync {
            assertFalse(gateway.isReady)
            gateway.onReady { fired.countDown() }
        }
        assertFalse("onReady fired without takeOff", fired.await(2, TimeUnit.SECONDS))
        assertFalse(gateway.isReady)
    }

    @Test
    fun s02_providerTakesCoresWholeSequenceBeforeTakeOffWithoutTouchingAirship() {
        val provider = AirshipEngagementProvider()
        instrumentation.runOnMainSync {
            provider.cancelPending()
            provider.setTrackingConsent(true)
            provider.start()
            provider.onGeofence(GeofenceEvent(place, Transition.ENTER, isInitialState = true, occurredAt = Instant.now()))
            provider.syncOccupancy("smoke", listOf(place), listOf("retired"))
            provider.onGeofence(GeofenceEvent(place, Transition.EXIT, isInitialState = false, occurredAt = Instant.now()))
            provider.setTrackingConsent(false)
            provider.syncOccupancy("smoke", emptyList(), emptyList())
            provider.cancelPending()
            provider.stop()
            provider.reset()
            provider.start()
            provider.stop()
        }
        // Give a (wrongly) scheduled readiness callback a chance to run and throw.
        Thread.sleep(1_000)
        instrumentation.waitForIdleSync()
        assertNull(provider.identity.value)
        assertFalse(LiveAirshipGateway().isReady)
    }

    /**
     * The hazard the gateway avoids is real: the entry point's channel accessor throws before
     * `takeOff` (`UAirship.shared()` on 19; `Airship.channel` on 20 / 21).
     */
    @Test
    fun s03_theChannelAccessorThrowsBeforeTakeOff() {
        val failure = runCatching { AirshipEntryPoint.channel }.exceptionOrNull()
        assertTrue("expected the channel accessor to throw before takeOff", failure != null)
        assertEquals(IllegalStateException::class.java, failure!!::class.java)
    }
}
