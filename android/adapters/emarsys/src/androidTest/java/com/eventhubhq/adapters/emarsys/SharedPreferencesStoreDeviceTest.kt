// EH-2526 Phase 9.5: e12 — the production visited-record store on real `SharedPreferences` (the iOS
// e12 on a private `UserDefaults` suite; `org.json` is a stub on the JVM, so this runs on a device),
// plus finding 6: `reset()` of a provider Core never started clears the record of an earlier process.
// No `Emarsys.setup`, no application code, no network.
package com.eventhubhq.adapters.emarsys

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import com.eventhubhq.core.port.PlaceKey
import com.eventhubhq.core.port.Transition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SharedPreferencesStoreDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext.applicationContext
    private val privateFile = "eventhub-emarsys-adapter-test-${UUID.randomUUID()}"

    private val t0: Instant = Instant.ofEpochSecond(1_800_000_000)
    private val clubhouse = Place(PlaceKey("dpwt2026", "12"), slug = "clubhouse", name = "Clubhouse", partnerName = null)
    private val hole18 = Place(PlaceKey("dpwt2026", "7"), slug = "hole_18_green", name = "Hole 18 Green", partnerName = null)
    private val dotted = PlaceKey("app.with.dots_and_underscores", "12")

    private class RecordingGateway : EmarsysGateway {
        val names = mutableListOf<String>()
        override fun track(eventName: String, attributes: Map<String, String>): Boolean {
            names += eventName
            return true
        }
    }

    @After
    fun tearDown() {
        context.deleteSharedPreferences(privateFile)
        productionPreferences().edit().remove(SharedPreferencesVisitedRecordStore.KEY).commit()
    }

    private fun productionPreferences() =
        context.getSharedPreferences(SharedPreferencesVisitedRecordStore.FILE_NAME, Context.MODE_PRIVATE)

    @Test
    fun e12_roundTripOnePrivateFileOneVersionedKeyClearUnreadableIsEmpty() {
        val preferences = context.getSharedPreferences(privateFile, Context.MODE_PRIVATE)
        val store = SharedPreferencesVisitedRecordStore(preferences)
        assertEquals(emptyMap<PlaceKey, Instant>(), store.read())

        val record: VisitedRecord = mapOf(clubhouse.key to t0, dotted to t0.plusMillis(500))
        store.write(record)
        assertEquals("eventhub.emarsys-adapter.visited.v1", SharedPreferencesVisitedRecordStore.KEY)
        assertTrue(preferences.contains("eventhub.emarsys-adapter.visited.v1"))
        assertEquals(record, SharedPreferencesVisitedRecordStore(preferences).read()) // a new process reads it

        // Through the provider: a write lands in the file, reset() removes the key.
        val provider = EmarsysEngagementProvider(30, RecordingGateway(), store) { t0.plusSeconds(60) }
        instrumentation.runOnMainSync {
            provider.onGeofence(GeofenceEvent(hole18, Transition.ENTER, isInitialState = false, occurredAt = t0.plusSeconds(60)))
        }
        assertEquals(t0.plusSeconds(60), SharedPreferencesVisitedRecordStore(preferences).read()[hole18.key])
        instrumentation.runOnMainSync { provider.reset() }
        assertFalse(preferences.contains(SharedPreferencesVisitedRecordStore.KEY))
        assertEquals(emptyMap<PlaceKey, Instant>(), store.read())

        // Unreadable values read as empty: not JSON, the wrong JSON shape, a non-string value.
        preferences.edit().putString(SharedPreferencesVisitedRecordStore.KEY, "not json").commit()
        assertEquals(emptyMap<PlaceKey, Instant>(), SharedPreferencesVisitedRecordStore(preferences).read())
        preferences.edit().putString(SharedPreferencesVisitedRecordStore.KEY, """[{"appId":"a"}]""").commit()
        assertEquals(emptyMap<PlaceKey, Instant>(), SharedPreferencesVisitedRecordStore(preferences).read())
        preferences.edit().putInt(SharedPreferencesVisitedRecordStore.KEY, 7).commit()
        assertEquals(emptyMap<PlaceKey, Instant>(), SharedPreferencesVisitedRecordStore(preferences).read())
    }

    /** Finding 6: Core calls `reset()` also in a process where the adapter was never started. */
    @Test
    fun e12b_resetOfANeverStartedProviderClearsTheRecordOfAnEarlierProcess() {
        productionPreferences().edit().remove(SharedPreferencesVisitedRecordStore.KEY).commit()
        val earlier = SharedPreferencesVisitedRecordStore(context) // what an earlier process wrote
        earlier.write(mapOf(clubhouse.key to t0))
        assertTrue(productionPreferences().contains(SharedPreferencesVisitedRecordStore.KEY))

        // A new process: the public constructor, no start(), only Core's reset().
        val provider = EmarsysEngagementProvider(instrumentation.targetContext, visitedRetentionDays = 30)
        instrumentation.runOnMainSync { provider.reset() }
        assertFalse(productionPreferences().contains(SharedPreferencesVisitedRecordStore.KEY))
    }
}
