// EH-2526 Phase 8.3: the pure half — 1.x tag grammar, right-anchored parsing, the occupancy diff
// and the custom-event payloads (t01–t10, the iOS vectors and numbers).
package com.eventhubhq.adapters.airship

import com.eventhubhq.adapters.airship.Fixtures.APP_ID
import com.eventhubhq.adapters.airship.Fixtures.clubhouse
import com.eventhubhq.adapters.airship.Fixtures.event
import com.eventhubhq.adapters.airship.Fixtures.fanZone
import com.eventhubhq.adapters.airship.Fixtures.hole18
import com.eventhubhq.core.port.Transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagGrammarTest {

    @Test
    fun `t01 the exact 1_x tag strings`() {
        assertEquals("clubhouse_12_pgaa2026", TagGrammar.permanentTag(clubhouse))
        assertEquals("live_clubhouse_12_pgaa2026", TagGrammar.liveTag(clubhouse))
        assertEquals("hole_18_green_7_pgaa2026", TagGrammar.permanentTag(hole18))
        assertEquals("live_hole_18_green_7_pgaa2026", TagGrammar.liveTag(hole18))
    }

    @Test
    fun `t02 slugs with underscores parse from the right (F7)`() {
        assertEquals(
            TagGrammar.LiveTag(slug = "hole_18_green", placeId = "7"),
            TagGrammar.parseLiveTag("live_hole_18_green_7_pgaa2026", appId = "pgaa2026"),
        )
        // An appId with `_` still anchors on the known id.
        assertEquals(
            TagGrammar.LiveTag(slug = "a_b", placeId = "1"),
            TagGrammar.parseLiveTag("live_a_b_1_ryder_cup", appId = "ryder_cup"),
        )
    }

    @Test
    fun `t03 permanent, foreign-app and malformed tags are not live tags of the app`() {
        val app = "pgaa2026"
        assertFalse(TagGrammar.isLiveTag("clubhouse_12_pgaa2026", app)) // permanent
        assertFalse(TagGrammar.isLiveTag("live_clubhouse_12_other", app)) // other app
        assertFalse(TagGrammar.isLiveTag("live_12_pgaa2026", app)) // no slug
        assertFalse(TagGrammar.isLiveTag("live__12_pgaa2026", app)) // empty slug
        assertFalse(TagGrammar.isLiveTag("live_clubhouse__pgaa2026", app)) // empty place id
        assertFalse(TagGrammar.isLiveTag("live_clubhouse_12_xpgaa2026", app)) // suffix is not `_<appId>`
        assertFalse(TagGrammar.isLiveTag("vip", app))
        assertFalse(TagGrammar.isLiveTag("live_clubhouse_12_pgaa2026", ""))
        assertTrue(TagGrammar.isLiveTag("live_clubhouse_12_pgaa2026", app))
    }

    @Test
    fun `t04 sync adds the missing live and permanent tags of inside`() {
        val edit = OccupancyDiff.edit(
            currentTags = listOf("clubhouse_12_pgaa2026", "vip"),
            appId = APP_ID,
            inside = listOf(clubhouse, hole18),
            retiredAppIds = emptyList(),
            additionsAllowed = true,
        )
        assertEquals(
            listOf("live_clubhouse_12_pgaa2026", "live_hole_18_green_7_pgaa2026", "hole_18_green_7_pgaa2026"),
            edit.add,
        )
        assertTrue(edit.remove.isEmpty())
    }

    @Test
    fun `t05 sync removes live tags of the app not in inside, permanent tags are never removed`() {
        val edit = OccupancyDiff.edit(
            currentTags = listOf(
                "live_clubhouse_12_pgaa2026", "clubhouse_12_pgaa2026",
                "live_fan-zone_3_pgaa2026", "fan-zone_3_pgaa2026",
            ),
            appId = APP_ID,
            inside = listOf(clubhouse),
            retiredAppIds = emptyList(),
            additionsAllowed = true,
        )
        assertTrue(edit.add.isEmpty())
        assertEquals(listOf("live_fan-zone_3_pgaa2026"), edit.remove)
    }

    @Test
    fun `t06 empty inside removes every live tag of the app, and nothing else`() {
        val current = listOf(
            "live_clubhouse_12_pgaa2026", "live_hole_18_green_7_pgaa2026",
            "clubhouse_12_pgaa2026", "live_clubhouse_12_dpwt", "vip",
        )
        val edit = OccupancyDiff.edit(current, APP_ID, emptyList(), emptyList(), additionsAllowed = true)
        assertTrue(edit.add.isEmpty())
        assertEquals(listOf("live_clubhouse_12_pgaa2026", "live_hole_18_green_7_pgaa2026"), edit.remove)
        assertEquals(TagEdit.NONE, OccupancyDiff.edit(emptyList(), APP_ID, emptyList(), emptyList(), additionsAllowed = true))
    }

    @Test
    fun `t07 live tags of retired app ids are removed, their permanent tags stay`() {
        val edit = OccupancyDiff.edit(
            currentTags = listOf(
                "live_clubhouse_12_pgaa2025", "clubhouse_12_pgaa2025",
                "live_range_4_rc2025", "live_range_4_dpwt",
            ),
            appId = APP_ID,
            inside = emptyList(),
            retiredAppIds = listOf("pgaa2025", "rc2025"),
            additionsAllowed = true,
        )
        assertEquals(listOf("live_clubhouse_12_pgaa2025", "live_range_4_rc2025"), edit.remove)
        assertTrue(edit.add.isEmpty())
    }

    @Test
    fun `t08 foreign tags are untouched`() {
        val foreign = listOf("vip", "newsletter", "live", "live_", "live_stream_fan", "live_x_1_otherapp", "loyalty_gold_member")
        val edit = OccupancyDiff.edit(foreign, APP_ID, listOf(clubhouse), listOf("pgaa2025"), additionsAllowed = true)
        assertTrue(edit.remove.isEmpty())
        assertEquals(listOf("live_clubhouse_12_pgaa2026", "clubhouse_12_pgaa2026"), edit.add)
    }

    @Test
    fun `t09 additions forbidden (consent false) - removals only`() {
        val edit = OccupancyDiff.edit(
            currentTags = listOf("live_fan-zone_3_pgaa2026"),
            appId = APP_ID,
            inside = listOf(clubhouse),
            retiredAppIds = emptyList(),
            additionsAllowed = false,
        )
        assertTrue(edit.add.isEmpty())
        assertEquals(listOf("live_fan-zone_3_pgaa2026"), edit.remove)
    }

    @Test
    fun `t10 custom events and transition edits carry the exact 1_x names`() {
        val entry = CustomEventPayload.forTransition(event(hole18, Transition.ENTER))!!
        assertEquals("eventhub_custom_entry_event", entry.name)
        assertEquals(mapOf("placeName" to "Hole 18 Green", "placeSlug" to "hole_18_green", "placeId" to "7"), entry.properties)
        val exit = CustomEventPayload.forTransition(event(hole18, Transition.EXIT))!!
        assertEquals("eventhub_custom_exit_event", exit.name)
        assertEquals(entry.properties, exit.properties)
        assertNull(CustomEventPayload.forTransition(event(hole18, Transition.ENTER, initial = true)))
        assertNull(CustomEventPayload.forTransition(event(hole18, Transition.EXIT, initial = true)))

        assertEquals(
            TagEdit(add = listOf("clubhouse_12_pgaa2026", "live_clubhouse_12_pgaa2026"), remove = emptyList()),
            OccupancyDiff.edit(event(clubhouse, Transition.ENTER)),
        )
        // F2: an exit stamps the permanent tag too.
        assertEquals(
            TagEdit(add = listOf("clubhouse_12_pgaa2026"), remove = listOf("live_clubhouse_12_pgaa2026")),
            OccupancyDiff.edit(event(clubhouse, Transition.EXIT)),
        )
    }
}
