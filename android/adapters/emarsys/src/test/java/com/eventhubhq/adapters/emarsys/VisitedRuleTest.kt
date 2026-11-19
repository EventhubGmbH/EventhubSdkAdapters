// EH-2526 Phase 9.3: the pure part of the Emarsys adapter — v01–v11 with the iOS vectors and numbers
// (`EmarsysVisitedRuleTests`; v11 is iOS Phase 10.12 (h)): event names and attributes, the retention
// window R and its boundaries, the clamp, pruning, the `PlaceKey` keying and the per-call decisions.
package com.eventhubhq.adapters.emarsys

import com.eventhubhq.adapters.emarsys.EventPayload.Companion.enter
import com.eventhubhq.adapters.emarsys.EventPayload.Companion.exit
import com.eventhubhq.adapters.emarsys.EventPayload.Companion.visited
import com.eventhubhq.adapters.emarsys.Fixtures.DAY
import com.eventhubhq.adapters.emarsys.Fixtures.T0
import com.eventhubhq.adapters.emarsys.Fixtures.clubhouse
import com.eventhubhq.adapters.emarsys.Fixtures.days
import com.eventhubhq.adapters.emarsys.Fixtures.event
import com.eventhubhq.adapters.emarsys.Fixtures.fanZone
import com.eventhubhq.adapters.emarsys.Fixtures.hole18
import com.eventhubhq.adapters.emarsys.Fixtures.place
import com.eventhubhq.core.port.Transition.ENTER
import com.eventhubhq.core.port.Transition.EXIT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisitedRuleTest {

    @Test
    fun `v01 the exact event names and the four string attributes`() {
        assertEquals("eventhub_geofence_enter", EventPayload.ENTER_EVENT_NAME)
        assertEquals("eventhub_geofence_exit", EventPayload.EXIT_EVENT_NAME)
        assertEquals("eventhub_place_visited", EventPayload.VISITED_EVENT_NAME)
        val expected = mapOf("place_id" to "7", "place_slug" to "hole_18_green", "place_name" to "Hole 18 Green", "app_id" to "dpwt2026")
        assertEquals(EventPayload("eventhub_geofence_enter", expected), enter(hole18))
        assertEquals(EventPayload("eventhub_geofence_exit", expected), exit(hole18))
        assertEquals(EventPayload("eventhub_place_visited", expected), visited(hole18))
    }

    @Test
    fun `v02 due - missing entry, exactly R and R minus 1 s are not due, R plus 1 s is`() {
        val rule = VisitedRule(retentionDays = 2)
        assertTrue(rule.isDue(lastSentAt = null, now = T0))
        assertFalse(rule.isDue(T0, now = T0))
        assertFalse(rule.isDue(T0, now = T0 + days(2) - java.time.Duration.ofSeconds(1)))
        assertFalse(rule.isDue(T0, now = T0 + days(2)))
        assertTrue(rule.isDue(T0, now = (T0 + days(2)).plusSeconds(1)))
    }

    @Test
    fun `v03 retention days below 1 clamp to 1`() {
        assertEquals(1, VisitedRule(0).retentionDays)
        assertEquals(1, VisitedRule(-5).retentionDays)
        assertEquals(1, VisitedRule(1).retentionDays)
        assertEquals(30, VisitedRule(30).retentionDays)
        assertEquals(DAY, VisitedRule(0).retention)
        assertEquals(86_400L, VisitedRule(0).retention.seconds)
    }

    @Test
    fun `v04 a write prunes every entry older than R and keeps the rest`() {
        val rule = VisitedRule(retentionDays = 2)
        val now = T0 + days(10)
        val record: VisitedRecord = mapOf(
            clubhouse.key to (now - days(2)).minusSeconds(1), // older than R → pruned
            fanZone.key to now - days(2), // exactly R → kept
        )
        assertEquals(mapOf(fanZone.key to now - days(2)), rule.pruned(record, now))

        // The write of an enter carries the prune.
        val decision = rule.decision(event(hole18, ENTER, at = now), record, now)
        assertEquals(mapOf(fanZone.key to now - days(2), hole18.key to now), decision.record)
    }

    @Test
    fun `v05 keyed by appId and placeId - the same place id under two apps is two keys`() {
        val rule = VisitedRule(retentionDays = 2)
        val other = place("12", slug = "clubhouse", appId = "pgaa2026", name = "Clubhouse")
        val record: VisitedRecord = mapOf(clubhouse.key to T0)
        assertNotEquals(clubhouse.key, other.key)
        val decision = rule.decisionForSync(listOf(other), record, T0)
        assertEquals(listOf(visited(other)), decision.events)
        assertEquals(mapOf(clubhouse.key to T0, other.key to T0), decision.record)
    }

    @Test
    fun `v06 a real enter always sends enter, then visited (no deduplication)`() {
        val rule = VisitedRule(retentionDays = 2)
        val record: VisitedRecord = mapOf(clubhouse.key to T0)
        val later = T0.plusSeconds(60)
        val decision = rule.decision(event(clubhouse, ENTER, at = later), record, later)
        assertEquals(listOf(enter(clubhouse), visited(clubhouse)), decision.events)
        assertEquals(mapOf(clubhouse.key to later), decision.record)
    }

    @Test
    fun `v07 an initial-state enter sends visited only when due, never an enter`() {
        val rule = VisitedRule(retentionDays = 2)
        val record: VisitedRecord = mapOf(clubhouse.key to T0)
        val within = rule.decision(event(clubhouse, ENTER, initial = true), record, T0 + DAY)
        assertEquals(VisitedDecision(emptyList(), record = null), within)

        val afterR = (T0 + days(2)).plusSeconds(1)
        val due = rule.decision(event(clubhouse, ENTER, initial = true, at = afterR), record, afterR)
        assertEquals(listOf(visited(clubhouse)), due.events)
        assertEquals(mapOf(clubhouse.key to afterR), due.record)

        val fresh = rule.decision(event(hole18, ENTER, initial = true), emptyMap(), T0)
        assertEquals(listOf(visited(hole18)), fresh.events)
    }

    @Test
    fun `v08 exits apply the visited-record rule (F2) - real exit = exit + visited if due, initial = visited if due`() {
        val rule = VisitedRule(retentionDays = 2)
        val real = rule.decision(event(fanZone, EXIT), emptyMap(), T0)
        assertEquals(listOf(exit(fanZone), visited(fanZone)), real.events)
        assertEquals(mapOf(fanZone.key to T0), real.record)

        val recent: VisitedRecord = mapOf(fanZone.key to T0)
        val realNotDue = rule.decision(event(fanZone, EXIT), recent, T0.plusSeconds(60))
        assertEquals(VisitedDecision(listOf(exit(fanZone)), record = null), realNotDue)

        val initial = rule.decision(event(fanZone, EXIT, initial = true), emptyMap(), T0)
        assertEquals(listOf(visited(fanZone)), initial.events)
        val initialNotDue = rule.decision(event(fanZone, EXIT, initial = true), recent, T0)
        assertEquals(VisitedDecision(emptyList(), record = null), initialNotDue)
    }

    @Test
    fun `v09 a sync sends visited for every due place in inside, in order, never an enter`() {
        val rule = VisitedRule(retentionDays = 2)
        val record: VisitedRecord = mapOf(clubhouse.key to T0)
        val now = T0 + DAY
        val decision = rule.decisionForSync(listOf(hole18, clubhouse, fanZone, hole18), record, now)
        assertEquals(listOf(visited(hole18), visited(fanZone)), decision.events) // duplicates send once
        assertEquals(mapOf(clubhouse.key to T0, hole18.key to now, fanZone.key to now), decision.record)
        assertEquals(VisitedDecision(emptyList(), record = null), rule.decisionForSync(listOf(clubhouse), record, now))
        assertEquals(VisitedDecision(emptyList(), record = null), rule.decisionForSync(emptyList(), record, now))
    }

    @Test
    fun `v10 R = 2 days on the clock - visits on day 0 and 1, quiet restart, due again on day 4`() {
        val rule = VisitedRule(retentionDays = 2)
        var record: VisitedRecord = emptyMap()
        fun apply(decision: VisitedDecision): List<String> {
            decision.record?.let { record = it }
            return decision.events.map { it.name }
        }
        val day1 = T0 + DAY
        val day2 = T0 + days(2)
        val day4 = T0 + days(4)
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited"), apply(rule.decision(event(clubhouse, ENTER, at = T0), record, T0)))
        assertEquals(listOf("eventhub_geofence_enter", "eventhub_place_visited"), apply(rule.decision(event(clubhouse, ENTER, at = day1), record, day1)))
        assertEquals(emptyList<String>(), apply(rule.decision(event(clubhouse, ENTER, initial = true, at = day2), record, day2)))
        assertEquals(emptyList<String>(), apply(rule.decisionForSync(listOf(clubhouse), record, day2)))
        assertEquals(listOf("eventhub_place_visited"), apply(rule.decisionForSync(listOf(clubhouse), record, day4)))
        assertEquals(mapOf(clubhouse.key to day4), record)
    }

    @Test
    fun `v11 a sync that sends nothing (an empty inside too) still prunes entries older than R`() {
        val rule = VisitedRule(retentionDays = 2)
        val now = T0 + days(3)
        val fresh = now - DAY
        val record: VisitedRecord = mapOf(clubhouse.key to T0, hole18.key to fresh) // clubhouse expired
        assertEquals(VisitedDecision(emptyList(), record = mapOf(hole18.key to fresh)), rule.decisionForSync(emptyList(), record, now))
        assertEquals(VisitedDecision(emptyList(), record = mapOf(hole18.key to fresh)), rule.decisionForSync(listOf(hole18), record, now))
        // Nothing expired: no write.
        assertEquals(VisitedDecision(emptyList(), record = null), rule.decisionForSync(emptyList(), mapOf(hole18.key to fresh), now))
    }
}
