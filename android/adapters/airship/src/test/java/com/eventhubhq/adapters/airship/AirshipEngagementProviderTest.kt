// EH-2526 Phase 8.4: `AirshipEngagementProvider` on a `FakeAirshipGateway` — a01–a12 with the iOS
// vectors and numbers (readiness queue, cutoff, sync superseding, generation, consent gating,
// initial state, F2, identity, the lifecycle edges and Core's exact call sequences; decision 10:
// the adapter sees only Core's public surface, so Core's sequences are replayed as scripts), plus
// the Android-only cases a13–a15 of decision 8.
package com.eventhubhq.adapters.airship

import com.eventhubhq.adapters.airship.FakeAirshipGateway.Call
import com.eventhubhq.adapters.airship.Fixtures.APP_ID
import com.eventhubhq.adapters.airship.Fixtures.T0
import com.eventhubhq.adapters.airship.Fixtures.clubhouse
import com.eventhubhq.adapters.airship.Fixtures.event
import com.eventhubhq.adapters.airship.Fixtures.fanZone
import com.eventhubhq.adapters.airship.Fixtures.hole18
import com.eventhubhq.adapters.airship.Fixtures.place
import com.eventhubhq.core.port.EngagementIdentity
import com.eventhubhq.core.port.Transition.ENTER
import com.eventhubhq.core.port.Transition.EXIT
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

@OptIn(ExperimentalCoroutinesApi::class)
class AirshipEngagementProviderTest {

    private fun make(tags: List<String> = emptyList(), now: Instant = T0): Pair<AirshipEngagementProvider, FakeAirshipGateway> {
        val gateway = FakeAirshipGateway(tags)
        return AirshipEngagementProvider(gateway) { now } to gateway
    }

    private fun identity(id: String) = EngagementIdentity(provider = "airship", id = id)

    private val clubhouseProps = mapOf("placeName" to "Clubhouse", "placeSlug" to "clubhouse", "placeId" to "12")

    @Test
    fun `a01 transitions are held until ready, at most 50, oldest dropped`() {
        val (provider, gateway) = make()
        provider.setTrackingConsent(true)
        provider.start()
        for (index in 0 until 55) {
            provider.onGeofence(event(place("$index", slug = "p$index"), ENTER))
        }
        assertTrue(gateway.calls.isEmpty())

        gateway.becomeReady(channelId = "ch-1")
        val tracked = gateway.trackedEvents
        assertEquals(50, tracked.size)
        assertEquals("5", tracked.first().properties["placeId"])
        assertEquals("54", tracked.last().properties["placeId"])
        assertTrue("live_p5_5_pgaa2026" in gateway.tags)
        assertFalse("live_p4_4_pgaa2026" in gateway.tags)
    }

    @Test
    fun `a02 transitions older than 5 minutes at delivery are dropped`() {
        val (provider, gateway) = make(now = T0.plusSeconds(300))
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER, at = T0.minusSeconds(1))) // 301 s old
        provider.onGeofence(event(hole18, ENTER, at = T0)) // exactly 300 s
        gateway.becomeReady()
        assertEquals(listOf("hole_18_green"), gateway.trackedEvents.map { it.properties["placeSlug"] })
        assertFalse("live_clubhouse_12_pgaa2026" in gateway.tags)

        // Same rule for an immediate delivery.
        provider.onGeofence(event(fanZone, ENTER, at = T0.minusSeconds(10)))
        assertEquals(1, gateway.trackedEvents.size)
    }

    @Test
    fun `a03 the latest sync supersedes, survives cancelPending and stop, applies first`() {
        val (provider, gateway) = make(tags = listOf("live_clubhouse_12_pgaa2026"))
        provider.start()
        provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        provider.syncOccupancy(APP_ID, listOf(hole18), emptyList())
        provider.cancelPending()
        provider.stop()
        gateway.becomeReady()
        assertEquals(
            listOf(
                Call.EditTags(
                    add = listOf("live_hole_18_green_7_pgaa2026", "hole_18_green_7_pgaa2026"),
                    remove = listOf("live_clubhouse_12_pgaa2026"),
                ),
            ),
            gateway.calls,
        )

        // Applied first: a transition queued before it is delivered after the sync.
        val (other, otherGateway) = make()
        other.onGeofence(event(fanZone, ENTER))
        other.syncOccupancy(APP_ID, listOf(fanZone), emptyList())
        otherGateway.becomeReady()
        assertEquals(
            Call.EditTags(add = listOf("live_fan-zone_3_pgaa2026", "fan-zone_3_pgaa2026"), remove = emptyList()),
            otherGateway.calls.first(),
        )
        assertEquals(1, otherGateway.trackedEvents.size)
    }

    @Test
    fun `a04 cancelPending voids queued transitions and earlier readiness work, never the identity attach`() {
        val (provider, gateway) = make()
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER)) // generation 0, callback scheduled
        provider.cancelPending() // generation 1, queue emptied
        provider.onGeofence(event(hole18, ENTER)) // generation 1, new callback
        assertEquals(3, gateway.onReadyRegistrations) // identity + g0 + g1
        assertNull(provider.identity.value)
        gateway.becomeReady(channelId = "ch-a04")
        assertEquals(listOf("7"), gateway.trackedEvents.map { it.properties["placeId"] }) // once, and only B
        assertFalse("live_clubhouse_12_pgaa2026" in gateway.tags)
        // Rev-14 note 3: the identity attach registered by start() survives cancelPending() (it is
        // keyed to the lifecycle, not the generation) and fires on the same readiness.
        assertEquals(identity("ch-a04"), provider.identity.value)

        // reset() and stop() bump the generation too.
        val (second, secondGateway) = make()
        second.onGeofence(event(clubhouse, ENTER))
        second.reset()
        second.onGeofence(event(fanZone, EXIT))
        second.stop()
        secondGateway.becomeReady()
        assertTrue(secondGateway.calls.isEmpty())
    }

    @Test
    fun `a05 consent false - no events, no additions, queue dropped, removals still apply`() {
        // Queue dropped by the withdrawal, not delivered after a later grant.
        val (queued, queuedGateway) = make()
        queued.setTrackingConsent(true)
        queued.onGeofence(event(clubhouse, ENTER))
        queued.setTrackingConsent(false)
        queued.setTrackingConsent(true)
        queuedGateway.becomeReady()
        assertTrue(queuedGateway.calls.isEmpty())

        val (provider, gateway) = make(tags = listOf("live_fan-zone_3_pgaa2026", "fan-zone_3_pgaa2026"))
        gateway.becomeReady()
        provider.setTrackingConsent(false)
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER))
        assertTrue(gateway.calls.isEmpty())
        provider.syncOccupancy(APP_ID, listOf(clubhouse), emptyList())
        assertEquals(listOf(Call.EditTags(add = emptyList(), remove = listOf("live_fan-zone_3_pgaa2026"))), gateway.calls)
        assertEquals(listOf("fan-zone_3_pgaa2026"), gateway.tags)
    }

    @Test
    fun `a06 consent null (unknown) forwards events and additions`() {
        val (provider, gateway) = make()
        gateway.becomeReady()
        provider.setTrackingConsent(null)
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER))
        provider.syncOccupancy(APP_ID, listOf(clubhouse, hole18), emptyList())
        assertEquals(
            listOf(
                Call.EditTags(add = listOf("clubhouse_12_pgaa2026", "live_clubhouse_12_pgaa2026"), remove = emptyList()),
                Call.Track("eventhub_custom_entry_event", clubhouseProps),
                Call.EditTags(add = listOf("live_hole_18_green_7_pgaa2026", "hole_18_green_7_pgaa2026"), remove = emptyList()),
            ),
            gateway.calls,
        )
    }

    @Test
    fun `a07 isInitialState - tags only, never a custom event`() {
        val (provider, gateway) = make()
        gateway.becomeReady()
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER, initial = true))
        provider.onGeofence(event(hole18, EXIT, initial = true))
        assertEquals(
            listOf(
                Call.EditTags(add = listOf("clubhouse_12_pgaa2026", "live_clubhouse_12_pgaa2026"), remove = emptyList()),
                Call.EditTags(add = listOf("hole_18_green_7_pgaa2026"), remove = listOf("live_hole_18_green_7_pgaa2026")),
            ),
            gateway.calls,
        )
        assertTrue(gateway.trackedEvents.isEmpty())
    }

    @Test
    fun `a08 a real exit stamps the permanent tag (F2) and sends the exit event`() {
        val (provider, gateway) = make(tags = listOf("live_clubhouse_12_pgaa2026"))
        gateway.becomeReady()
        provider.start()
        provider.onGeofence(event(clubhouse, EXIT))
        assertEquals(
            listOf(
                Call.EditTags(add = listOf("clubhouse_12_pgaa2026"), remove = listOf("live_clubhouse_12_pgaa2026")),
                Call.Track("eventhub_custom_exit_event", clubhouseProps),
            ),
            gateway.calls,
        )
        assertEquals(listOf("clubhouse_12_pgaa2026"), gateway.tags)
    }

    @Test
    fun `a09 identity replays, re-emits on a channel change, null after stop`() = runTest {
        val (provider, gateway) = make()
        val seen = mutableListOf<EngagementIdentity?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { provider.identity.collect { seen += it } }

        provider.start()
        assertEquals(listOf<EngagementIdentity?>(null), seen)
        gateway.becomeReady(channelId = "ch-1")
        assertEquals(listOf(null, identity("ch-1")), seen)
        gateway.changeChannelId("ch-1") // Airship repeating the same id is de-duplicated
        assertEquals(listOf(null, identity("ch-1")), seen)

        val late = mutableListOf<EngagementIdentity?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { provider.identity.collect { late += it } }
        assertEquals(listOf(identity("ch-1")), late)

        gateway.changeChannelId("ch-2")
        assertEquals(listOf(null, identity("ch-1"), identity("ch-2")), seen)

        provider.stop()
        assertNull(seen.last())
        gateway.changeChannelId("ch-3")
        assertEquals(listOf(null, identity("ch-1"), identity("ch-2"), null), seen)

        provider.start() // already ready: attaches at once
        assertEquals(identity("ch-3"), seen.last())
    }

    @Test
    fun `a10 consent, the empty sync and stop without start (crash recovery)`() = runTest {
        val stale = listOf("live_clubhouse_12_pgaa2026", "live_range_4_pgaa2025", "clubhouse_12_pgaa2026")
        val (provider, gateway) = make(tags = stale)
        val seen = mutableListOf<EngagementIdentity?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { provider.identity.collect { seen += it } }

        provider.setTrackingConsent(true)
        provider.syncOccupancy(APP_ID, emptyList(), listOf("pgaa2025"))
        provider.stop()
        gateway.becomeReady(channelId = "ch-1")
        assertEquals(
            listOf(Call.EditTags(add = emptyList(), remove = listOf("live_clubhouse_12_pgaa2026", "live_range_4_pgaa2025"))),
            gateway.calls,
        )
        assertEquals(listOf("clubhouse_12_pgaa2026"), gateway.tags)
        assertTrue(seen.all { it == null }) // never started: no identity
    }

    @Test
    fun `a11 start and stop are idempotent, stop then start reattaches`() {
        val (provider, gateway) = make()
        provider.start()
        provider.start()
        assertEquals(1, gateway.onReadyRegistrations)
        provider.stop()
        provider.stop()
        gateway.becomeReady(channelId = "ch-1")
        assertNull(provider.identity.value) // the stopped start's attach is void
        assertEquals(0, gateway.activeListeners)

        provider.start()
        assertEquals(identity("ch-1"), provider.identity.value)
        provider.start()
        provider.stop()
        assertNull(provider.identity.value)
        assertEquals(0, gateway.activeListeners)
    }

    @Test
    fun `a12 Core's call sequences - start, consent change, tournament switch, stop, reset`() {
        val (provider, gateway) = make(tags = listOf("live_clubhouse_12_pgaa2025", "vip"))
        gateway.becomeReady(channelId = "ch-1")

        // start commit + activate (§2.2): cancelPending → consent → start → reconciliation → sync.
        provider.cancelPending()
        provider.setTrackingConsent(null)
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER, initial = true))
        provider.syncOccupancy(APP_ID, listOf(clubhouse), listOf("pgaa2025"))
        // An observed crossing + its sync.
        provider.onGeofence(event(hole18, ENTER))
        provider.syncOccupancy(APP_ID, listOf(clubhouse, hole18), listOf("pgaa2025"))
        assertEquals(
            listOf(
                Call.EditTags(add = listOf("clubhouse_12_pgaa2026", "live_clubhouse_12_pgaa2026"), remove = emptyList()),
                Call.EditTags(add = emptyList(), remove = listOf("live_clubhouse_12_pgaa2025")),
                Call.EditTags(add = listOf("hole_18_green_7_pgaa2026", "live_hole_18_green_7_pgaa2026"), remove = emptyList()),
                Call.Track(
                    "eventhub_custom_entry_event",
                    mapOf("placeName" to "Hole 18 Green", "placeSlug" to "hole_18_green", "placeId" to "7"),
                ),
            ),
            gateway.calls,
        ) // the second sync finds nothing to change
        assertEquals(identity("ch-1"), provider.identity.value)

        // Consent false (removals only), then true + the repairing sync.
        gateway.clearCalls()
        provider.setTrackingConsent(false)
        provider.onGeofence(event(fanZone, ENTER))
        provider.syncOccupancy(APP_ID, listOf(clubhouse), listOf("pgaa2025"))
        provider.setTrackingConsent(true)
        provider.syncOccupancy(APP_ID, listOf(clubhouse, fanZone), listOf("pgaa2025"))
        assertEquals(
            listOf(
                Call.EditTags(add = emptyList(), remove = listOf("live_hole_18_green_7_pgaa2026")),
                Call.EditTags(add = listOf("live_fan-zone_3_pgaa2026", "fan-zone_3_pgaa2026"), remove = emptyList()),
            ),
            gateway.calls,
        )

        // Tournament switch: cancelPending → consent → (adapter stays started) → the new app's sync.
        gateway.clearCalls()
        provider.cancelPending()
        provider.setTrackingConsent(true)
        provider.start()
        provider.syncOccupancy("dpwt", emptyList(), listOf(APP_ID, "pgaa2025"))
        assertEquals(
            listOf(Call.EditTags(add = emptyList(), remove = listOf("live_clubhouse_12_pgaa2026", "live_fan-zone_3_pgaa2026"))),
            gateway.calls,
        )

        // stop() body: the empty sync, then stop(); reset() after it.
        gateway.clearCalls()
        provider.syncOccupancy("dpwt", emptyList(), listOf(APP_ID, "pgaa2025"))
        provider.stop()
        provider.reset()
        assertTrue(gateway.calls.isEmpty())
        assertNull(provider.identity.value)
        assertEquals(
            setOf("vip", "clubhouse_12_pgaa2026", "hole_18_green_7_pgaa2026", "fan-zone_3_pgaa2026"),
            gateway.tags.toSet(),
        )
    }

    // region Android-only cases (decision 8)

    @Test
    fun `a13 channel-id emissions from background threads - published, and never after stop`() {
        val (provider, gateway) = make()
        gateway.becomeReady(channelId = "ch-1")
        provider.start()
        assertEquals(identity("ch-1"), provider.identity.value)

        thread { gateway.changeChannelId("ch-2") }.join()
        assertEquals(identity("ch-2"), provider.identity.value)

        // A late delivery to the listener that stop() removed (Airship already iterating its
        // listener list) must not resurrect the identity.
        val removed = gateway.everyListener.single()
        provider.stop()
        thread { removed("ch-9") }.join()
        assertNull(provider.identity.value)

        // stop() racing emitters on four threads: once stop() has returned, the identity is null
        // and stays null.
        provider.start()
        val go = CountDownLatch(1)
        val emitters = (1..4).map { worker ->
            thread {
                go.await()
                repeat(500) { gateway.changeChannelId("ch-$worker-$it") }
            }
        }
        go.countDown()
        provider.stop()
        emitters.forEach { it.join() }
        assertNull(provider.identity.value)
        assertEquals(0, gateway.activeListeners)
    }

    @Test
    fun `a14 start twice attaches once`() {
        val (provider, gateway) = make()
        provider.start()
        provider.start()
        gateway.becomeReady(channelId = "ch-1")
        assertEquals(1, gateway.onReadyRegistrations)
        assertEquals(1, gateway.activeListeners)
        assertEquals(identity("ch-1"), provider.identity.value)
    }

    @Test
    fun `a15 readiness reached after Core's start sequence was queued in full`() {
        // takeOff is asynchronous on Android (finding 6): Core's whole start commit + activate
        // arrives before Airship is ready.
        val (provider, gateway) = make(tags = listOf("live_clubhouse_12_pgaa2025", "vip"))
        provider.cancelPending()
        provider.setTrackingConsent(null)
        provider.start()
        provider.onGeofence(event(clubhouse, ENTER, initial = true))
        provider.syncOccupancy(APP_ID, listOf(clubhouse), listOf("pgaa2025"))
        provider.onGeofence(event(hole18, ENTER))
        provider.syncOccupancy(APP_ID, listOf(clubhouse, hole18), listOf("pgaa2025"))
        assertTrue(gateway.calls.isEmpty())
        assertNull(provider.identity.value)

        gateway.becomeReady(channelId = "ch-1")
        assertEquals(
            listOf(
                // The latest sync first (one edit), then the held transitions in order.
                Call.EditTags(
                    add = listOf(
                        "live_clubhouse_12_pgaa2026", "clubhouse_12_pgaa2026",
                        "live_hole_18_green_7_pgaa2026", "hole_18_green_7_pgaa2026",
                    ),
                    remove = listOf("live_clubhouse_12_pgaa2025"),
                ),
                Call.EditTags(add = listOf("clubhouse_12_pgaa2026", "live_clubhouse_12_pgaa2026"), remove = emptyList()),
                Call.EditTags(add = listOf("hole_18_green_7_pgaa2026", "live_hole_18_green_7_pgaa2026"), remove = emptyList()),
                Call.Track(
                    "eventhub_custom_entry_event",
                    mapOf("placeName" to "Hole 18 Green", "placeSlug" to "hole_18_green", "placeId" to "7"),
                ),
            ),
            gateway.calls,
        )
        assertEquals(identity("ch-1"), provider.identity.value)
        assertEquals(2, gateway.onReadyRegistrations) // identity + one delivery callback
    }

    // endregion
}
