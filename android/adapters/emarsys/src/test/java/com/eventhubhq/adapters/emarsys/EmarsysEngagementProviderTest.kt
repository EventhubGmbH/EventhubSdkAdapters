// EH-2526 Phase 9.4: `EmarsysEngagementProvider` on a `FakeEmarsysGateway`, an in-memory store and a
// clock — e01–e11 and e13 with the iOS vectors and numbers (`EmarsysEngagementProviderTests`): the
// adapter side of the DPWT acceptance test (spec §5 cases 1–3, 6, 8), F2, the cutoff, reset / stop,
// identity, the lifecycle edges and Core's exact call sequences (replayed as scripts: the adapter
// sees only Core's public surface). e12 (the production store) runs on a device
// (`SharedPreferencesStoreDeviceTest`); e13 is iOS Phase 10.12 (h); e14–e17 are Android-only
// (e15–e17: Ben's decision C — a decision Emarsys rejected leaves the record untouched).
package com.eventhubhq.adapters.emarsys

import com.eventhubhq.adapters.emarsys.FakeEmarsysGateway.Call
import com.eventhubhq.adapters.emarsys.Fixtures.APP_ID
import com.eventhubhq.adapters.emarsys.Fixtures.DAY
import com.eventhubhq.adapters.emarsys.Fixtures.T0
import com.eventhubhq.adapters.emarsys.Fixtures.attributes
import com.eventhubhq.adapters.emarsys.Fixtures.clubhouse
import com.eventhubhq.adapters.emarsys.Fixtures.days
import com.eventhubhq.adapters.emarsys.Fixtures.event
import com.eventhubhq.adapters.emarsys.Fixtures.fanZone
import com.eventhubhq.adapters.emarsys.Fixtures.hole18
import com.eventhubhq.adapters.emarsys.Fixtures.place
import com.eventhubhq.core.port.EngagementIdentity
import com.eventhubhq.core.port.Transition.ENTER
import com.eventhubhq.core.port.Transition.EXIT
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class EmarsysEngagementProviderTest {

    private class Rig(
        val provider: EmarsysEngagementProvider,
        val gateway: FakeEmarsysGateway,
        val store: InMemoryVisitedRecordStore,
        val clock: TestClock,
    )

    private fun make(
        retentionDays: Int = 30,
        store: InMemoryVisitedRecordStore = InMemoryVisitedRecordStore(),
        clock: TestClock = TestClock(),
    ): Rig {
        val gateway = FakeEmarsysGateway()
        val provider = EmarsysEngagementProvider(retentionDays, gateway, store) { clock.now }
        return Rig(provider, gateway, store, clock)
    }

    /** Core's start commit + activate (§2.2): cancelPending → consent → start. */
    private fun coreStart(provider: EmarsysEngagementProvider, consent: Boolean? = true) {
        provider.cancelPending()
        provider.setTrackingConsent(consent)
        provider.start()
    }

    @Test
    fun `e01 §5 (1) - the first real enter sends exactly one enter and one visited, with the four attributes`() {
        val rig = make()
        coreStart(rig.provider)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = rig.clock.now))
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList()) // Core's sync after it
        assertEquals(
            listOf(Call("eventhub_geofence_enter", attributes(clubhouse)), Call("eventhub_place_visited", attributes(clubhouse))),
            rig.gateway.calls,
        )
        assertEquals(mapOf(clubhouse.key to T0), rig.store.record)
    }

    @Test
    fun `e02 §5 (2) - a restart while still inside (initial enter within R) sends neither`() {
        val store = InMemoryVisitedRecordStore()
        val clock = TestClock()
        val first = make(store = store, clock = clock)
        coreStart(first.provider)
        first.provider.onGeofence(event(clubhouse, ENTER, at = clock.now))

        clock.advance(Duration.ofHours(1)) // a new process: a new adapter over the same persisted record
        val second = make(store = store, clock = clock)
        coreStart(second.provider)
        second.provider.onGeofence(event(clubhouse, ENTER, initial = true, at = clock.now))
        second.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(emptyList<Call>(), second.gateway.calls)
    }

    @Test
    fun `e03 §5 (3) - a fresh install started inside sends one visited and no enter`() {
        val rig = make()
        coreStart(rig.provider)
        rig.provider.onGeofence(event(fanZone, ENTER, initial = true, at = rig.clock.now))
        rig.provider.syncOccupancy(APP_ID, listOf(fanZone), emptyList())
        assertEquals(listOf("eventhub_place_visited"), rig.gateway.names)
        assertEquals(attributes(fanZone), rig.gateway.calls.first().attributes)
    }

    @Test
    fun `e04 §5 (6) - consent false sends nothing and leaves the record, the sync after the grant sends visited, no enter`() {
        val rig = make()
        coreStart(rig.provider, consent = false)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = rig.clock.now))
        rig.provider.onGeofence(event(clubhouse, EXIT, at = rig.clock.now))
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(emptyMap<Any, Any>(), rig.store.record)
        assertEquals(0, rig.store.writes)

        // Consent granted while still inside: Core's consent change → syncOccupancy.
        rig.provider.setTrackingConsent(true)
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(listOf("eventhub_place_visited"), rig.gateway.names)

        // null forwards like true.
        rig.gateway.clearCalls()
        rig.provider.setTrackingConsent(null)
        rig.provider.onGeofence(event(hole18, ENTER, at = rig.clock.now))
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited"), rig.gateway.names)
    }

    @Test
    fun `e05 §5 (8) - R = 2 days, day-0 and day-1 enters send visited, a restart inside within R none, a sync on day 4 again`() {
        val store = InMemoryVisitedRecordStore()
        val clock = TestClock()
        val rig = make(retentionDays = 2, store = store, clock = clock)
        coreStart(rig.provider)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = clock.now)) // day 0
        rig.provider.onGeofence(event(clubhouse, EXIT, at = clock.now))
        clock.advance(DAY)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = clock.now)) // day 1
        assertEquals(
            listOf(
                "eventhub_geofence_enter", "eventhub_place_visited",
                "eventhub_geofence_exit",
                "eventhub_geofence_enter", "eventhub_place_visited",
            ),
            rig.gateway.names,
        )

        clock.advance(DAY) // day 2, restart inside
        val restarted = make(retentionDays = 2, store = store, clock = clock)
        coreStart(restarted.provider)
        restarted.provider.onGeofence(event(clubhouse, ENTER, initial = true, at = clock.now))
        restarted.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(emptyList<Call>(), restarted.gateway.calls)

        clock.advance(days(2)) // day 4
        restarted.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(listOf("eventhub_place_visited"), restarted.gateway.names)
        assertEquals(mapOf(clubhouse.key to clock.now), store.record)
    }

    @Test
    fun `e06 F2 - a real exit sends exit + visited if due, an initial exit only visited if due`() {
        val rig = make(retentionDays = 2)
        coreStart(rig.provider)
        rig.provider.onGeofence(event(fanZone, EXIT, at = rig.clock.now)) // enter was dropped
        assertEquals(listOf("eventhub_geofence_exit", "eventhub_place_visited"), rig.gateway.names)

        rig.gateway.clearCalls()
        rig.provider.onGeofence(event(fanZone, EXIT, at = rig.clock.now)) // not due
        assertEquals(listOf("eventhub_geofence_exit"), rig.gateway.names)

        rig.gateway.clearCalls()
        rig.provider.onGeofence(event(hole18, EXIT, initial = true, at = rig.clock.now))
        rig.provider.onGeofence(event(fanZone, EXIT, initial = true, at = rig.clock.now))
        assertEquals(listOf(Call("eventhub_place_visited", attributes(hole18))), rig.gateway.calls)
    }

    @Test
    fun `e07 transitions older than 5 minutes are dropped whole, exactly 5 minutes is delivered`() {
        val rig = make()
        coreStart(rig.provider)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = rig.clock.now.minusSeconds(301)))
        rig.provider.onGeofence(event(fanZone, EXIT, initial = true, at = rig.clock.now.minusSeconds(301)))
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(emptyMap<Any, Any>(), rig.store.record)

        rig.provider.onGeofence(event(hole18, ENTER, at = rig.clock.now.minusSeconds(300)))
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited"), rig.gateway.names)
    }

    @Test
    fun `e08 reset() clears the record (the next sync sends visited), stop() keeps it`() {
        val rig = make()
        coreStart(rig.provider)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = rig.clock.now))
        rig.provider.stop()
        assertEquals(mapOf(clubhouse.key to T0), rig.store.record)

        rig.gateway.clearCalls()
        coreStart(rig.provider)
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(emptyList<Call>(), rig.gateway.calls)

        rig.provider.reset()
        assertEquals(emptyMap<Any, Any>(), rig.store.record)
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(listOf("eventhub_place_visited"), rig.gateway.names)
    }

    @Test
    fun `e09 identity is null for every collector, before and after start - stop, and never changes`() = runTest {
        val rig = make()
        val seen = mutableListOf<EngagementIdentity?>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { rig.provider.identity.collect { seen += it } }
        coreStart(rig.provider)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = rig.clock.now))
        rig.provider.stop()
        rig.provider.start()
        val late = mutableListOf<EngagementIdentity?>()
        val lateCollector = launch(UnconfinedTestDispatcher(testScheduler)) { rig.provider.identity.collect { late += it } }
        lateCollector.cancel()
        collector.cancel()
        assertEquals(listOf<EngagementIdentity?>(null), seen)
        assertEquals(listOf<EngagementIdentity?>(null), late)
        assertNull(rig.provider.identity.value)
    }

    @Test
    fun `e10 stop() without start() (crash recovery), idempotent start - stop, cancelPending is a generation bump only`() {
        val rig = make()
        // Core's recovery of a stopping intent on a fresh adapter: consent → empty sync → stop.
        rig.provider.setTrackingConsent(true)
        rig.provider.syncOccupancy(APP_ID, emptyList(), listOf("pgaa2025"))
        rig.provider.stop()
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(1, rig.provider.generation)

        rig.provider.start()
        rig.provider.start()
        rig.provider.stop()
        rig.provider.stop()
        rig.provider.cancelPending()
        assertEquals(4, rig.provider.generation)
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(0, rig.store.writes)

        // After stop() → start() the adapter forwards again.
        coreStart(rig.provider)
        rig.provider.onGeofence(event(hole18, ENTER, at = rig.clock.now))
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited"), rig.gateway.names)
    }

    @Test
    fun `e11 Core's call sequences - start commit, an observed crossing, tournament switch, stop body, reset`() {
        val rig = make()

        // start commit + activate: cancelPending → consent → start → reconciliation (initial state) → sync.
        coreStart(rig.provider, consent = null)
        rig.provider.onGeofence(event(clubhouse, ENTER, initial = true, at = rig.clock.now))
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), listOf("pgaa2025"))
        // An observed crossing + its sync.
        rig.clock.advance(Duration.ofSeconds(60))
        rig.provider.onGeofence(event(hole18, ENTER, at = rig.clock.now))
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse, hole18), listOf("pgaa2025"))
        assertEquals(
            listOf(
                Call("eventhub_place_visited", attributes(clubhouse)),
                Call("eventhub_geofence_enter", attributes(hole18)),
                Call("eventhub_place_visited", attributes(hole18)),
            ),
            rig.gateway.calls,
        ) // the second sync finds both places recorded

        // Tournament switch: cancelPending → consent → (adapter stays started) → the new app's sync,
        // with the old app as a retired id — nothing to retire on Emarsys, its record entries stay.
        rig.gateway.clearCalls()
        val pgaaClubhouse = place("12", slug = "clubhouse", appId = "pgaa2026", name = "Clubhouse")
        rig.provider.cancelPending()
        rig.provider.setTrackingConsent(true)
        rig.provider.syncOccupancy("pgaa2026", listOf(pgaaClubhouse), listOf(APP_ID))
        assertEquals(listOf(Call("eventhub_place_visited", attributes(pgaaClubhouse))), rig.gateway.calls)
        assertEquals(setOf(clubhouse.key, hole18.key, pgaaClubhouse.key), rig.store.record.keys)

        // stop() body: the empty sync, then stop(); reset() after it (Core's reset tail).
        rig.gateway.clearCalls()
        rig.provider.syncOccupancy("pgaa2026", emptyList(), listOf(APP_ID))
        rig.provider.stop()
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(3, rig.store.record.size)
        rig.provider.reset()
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(emptyMap<Any, Any>(), rig.store.record)
    }

    @Test
    fun `e13 an empty sync (Core's stop body) prunes expired record entries, sends nothing, consent false leaves the record`() {
        val clock = TestClock(T0 + days(40))
        val fresh = clock.now - DAY
        val store = InMemoryVisitedRecordStore(mapOf(clubhouse.key to T0, hole18.key to fresh)) // R = 30: clubhouse expired
        val rig = make(store = store, clock = clock)
        rig.provider.setTrackingConsent(false)
        rig.provider.syncOccupancy(APP_ID, emptyList(), emptyList())
        assertEquals(0, store.writes)
        rig.provider.setTrackingConsent(true)
        rig.provider.syncOccupancy(APP_ID, emptyList(), emptyList())
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(mapOf(hole18.key to fresh), store.record)
        assertEquals(1, store.writes)
        rig.provider.syncOccupancy(APP_ID, emptyList(), emptyList())
        assertEquals(1, store.writes) // nothing left to prune: no further write
    }

    @Test
    fun `e14 Android - visitedRetentionDays below 1 is treated as 1 by the provider`() {
        val clock = TestClock()
        val rig = make(retentionDays = 0, clock = clock)
        coreStart(rig.provider)
        rig.provider.onGeofence(event(clubhouse, ENTER, at = clock.now))
        clock.advance(DAY)
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList()) // exactly 1 day: not due
        clock.advance(Duration.ofSeconds(1))
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList()) // 1 day + 1 s: due
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited", "eventhub_place_visited"), rig.gateway.names)
        assertEquals(2, rig.store.writes)
    }

    @Test
    fun `e15 decision C - a sync rejected by Emarsys leaves the store untouched, the next accepted sync sends visited and writes`() {
        val rig = make()
        coreStart(rig.provider)
        rig.gateway.rejects = true // before Emarsys.setup
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(listOf(Call("eventhub_place_visited", attributes(clubhouse))), rig.gateway.calls) // attempted
        assertEquals(emptyMap<Any, Any>(), rig.store.record)
        assertEquals(0, rig.store.writes)

        rig.gateway.clearCalls()
        rig.gateway.rejects = false // Emarsys is set up
        rig.clock.advance(Duration.ofSeconds(60))
        rig.provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(listOf("eventhub_place_visited"), rig.gateway.names)
        assertEquals(mapOf(clubhouse.key to rig.clock.now), rig.store.record)
        assertEquals(1, rig.store.writes)
    }

    @Test
    fun `e16 decision C - a real enter rejected by Emarsys attempts enter and visited, writes nothing, the next sync sends visited (the enter is lost)`() {
        val rig = make()
        coreStart(rig.provider)
        rig.gateway.rejects = true
        rig.provider.onGeofence(event(hole18, ENTER, at = rig.clock.now))
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited"), rig.gateway.names) // both attempted, in order
        assertEquals(emptyMap<Any, Any>(), rig.store.record)
        assertEquals(0, rig.store.writes)

        rig.gateway.clearCalls()
        rig.gateway.rejects = false
        rig.provider.syncOccupancy(APP_ID, listOf(hole18), emptyList())
        assertEquals(listOf(Call("eventhub_place_visited", attributes(hole18))), rig.gateway.calls) // no enter replayed
        assertEquals(mapOf(hole18.key to T0), rig.store.record)
    }

    @Test
    fun `e17 decision C - an empty sync that only prunes still writes, and a rejected decision does not prune either`() {
        val clock = TestClock(T0 + days(40))
        val fresh = clock.now - DAY
        val store = InMemoryVisitedRecordStore(mapOf(clubhouse.key to T0, hole18.key to fresh)) // R = 30: clubhouse expired
        val rig = make(store = store, clock = clock)
        rig.provider.setTrackingConsent(true)

        // A rejected decision with a prune in it: the store stays exactly as it was.
        rig.gateway.rejects = true
        rig.provider.syncOccupancy(APP_ID, listOf(fanZone), emptyList())
        assertEquals(listOf("eventhub_place_visited"), rig.gateway.names)
        assertEquals(mapOf(clubhouse.key to T0, hole18.key to fresh), store.record)
        assertEquals(0, store.writes)

        // Nothing to send (an empty sync): the prune is written — no rejection is involved, even while
        // Emarsys would reject.
        rig.gateway.clearCalls()
        rig.provider.syncOccupancy(APP_ID, emptyList(), emptyList())
        assertEquals(emptyList<Call>(), rig.gateway.calls)
        assertEquals(mapOf(hole18.key to fresh), store.record)
        assertEquals(1, store.writes)
    }
}
