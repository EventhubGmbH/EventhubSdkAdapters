// EH-2526 Phase 9.5: the live gateway against the real Emarsys library on a device, before any
// `Emarsys.setup` (decision 8, second half). No Emarsys configuration, no application code, no
// network: the test APK never calls `setup`. On Android such a call throws on the calling thread
// (9.2); nothing of it may leave the adapter, and nothing may crash the process later.
package com.eventhubhq.adapters.emarsys

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.emarsys.Emarsys
import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import com.eventhubhq.core.port.PlaceKey
import com.eventhubhq.core.port.Transition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class BeforeSetupSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext.applicationContext

    private val place = Place(PlaceKey(appId = "smoke", placeId = "1"), slug = "gate", name = "Gate", partnerName = null)

    @After
    fun tearDown() {
        context.getSharedPreferences(SharedPreferencesVisitedRecordStore.FILE_NAME, Context.MODE_PRIVATE)
            .edit().remove(SharedPreferencesVisitedRecordStore.KEY).commit()
    }

    @Test
    fun s01_liveGatewayContainsTheBeforeSetupFailure() {
        val gateway = LiveEmarsysGateway()
        instrumentation.runOnMainSync {
            gateway.track(EventPayload.ENTER_EVENT_NAME, mapOf("place_id" to "1"))
            gateway.track(EventPayload.VISITED_EVENT_NAME, mapOf("place_id" to "1"))
        }
        // Give a (wrongly) scheduled background failure a chance to surface.
        Thread.sleep(1_000)
        instrumentation.waitForIdleSync()
        assertTrue(IllegalStateException::class.java.name in LiveEmarsysGateway.warned)
    }

    @Test
    fun s02_providerTakesCoresWholeSequenceBeforeSetupWithoutThrowing() {
        val provider = EmarsysEngagementProvider(instrumentation.targetContext, visitedRetentionDays = 30)
        instrumentation.runOnMainSync {
            provider.cancelPending()
            provider.setTrackingConsent(true)
            provider.start()
            provider.onGeofence(GeofenceEvent(place, Transition.ENTER, isInitialState = true, occurredAt = Instant.now()))
            provider.syncOccupancy("smoke", listOf(place), listOf("retired"))
            provider.onGeofence(GeofenceEvent(place, Transition.ENTER, isInitialState = false, occurredAt = Instant.now()))
            provider.onGeofence(GeofenceEvent(place, Transition.EXIT, isInitialState = false, occurredAt = Instant.now()))
            provider.setTrackingConsent(false)
            provider.syncOccupancy("smoke", emptyList(), emptyList())
            provider.cancelPending()
            provider.stop()
            provider.reset()
            provider.start()
            provider.stop()
        }
        Thread.sleep(1_000)
        instrumentation.waitForIdleSync()
        assertNull(provider.identity.value)
    }

    /**
     * Ben's decision C on the real library: the provider with the live gateway and the real store,
     * given a sync of one place before `Emarsys.setup`, leaves the preferences key absent — the
     * rejected `eventhub_place_visited` does not mark the place as visited.
     */
    @Test
    fun s04_aRejectedSyncBeforeSetupLeavesTheVisitedRecordAbsent() {
        val preferences = context.getSharedPreferences(SharedPreferencesVisitedRecordStore.FILE_NAME, Context.MODE_PRIVATE)
        preferences.edit().remove(SharedPreferencesVisitedRecordStore.KEY).commit()
        val provider = EmarsysEngagementProvider(instrumentation.targetContext, visitedRetentionDays = 30)
        instrumentation.runOnMainSync {
            provider.cancelPending()
            provider.setTrackingConsent(true)
            provider.start()
            provider.syncOccupancy("smoke", listOf(place), emptyList())
        }
        instrumentation.waitForIdleSync()
        assertFalse(preferences.contains(SharedPreferencesVisitedRecordStore.KEY))
        assertFalse(SharedPreferencesVisitedRecordStore.decode(preferences).containsKey(place.key))
    }

    /** The hazard the gateway contains is real: `trackCustomEvent` throws before `Emarsys.setup`. */
    @Test
    fun s03_trackCustomEventThrowsBeforeSetup() {
        val failure = runCatching { Emarsys.trackCustomEvent("eventhub_smoke", mapOf("a" to "b"), null) }.exceptionOrNull()
        assertEquals(IllegalStateException::class.java, failure?.javaClass)
    }
}
