// EventhubEmarsysAdapter 2.0.1 — Emarsys Android 3.10.x / 3.11.x (not 3.11.1). Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The pure part of the adapter (EH-2526 Phase 9, decision 6; design spec §5): the three custom events
// with their attributes, and the visited-record rule that decides when `eventhub_place_visited` is
// sent. Nothing here touches Emarsys or storage. Ported 1:1 from the iOS adapter (`EmarsysVisitedRule`).
package com.eventhubhq.adapters.emarsys

import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import com.eventhubhq.core.port.PlaceKey
import com.eventhubhq.core.port.Transition
import java.time.Duration
import java.time.Instant

/**
 * The adapter's own record of `eventhub_place_visited` sends: `PlaceKey → lastSentAt`. Keyed by
 * `(appId, placeId)`, so the same place id under two installations is two entries.
 */
internal typealias VisitedRecord = Map<PlaceKey, Instant>

/** An Emarsys custom event: a name and string attributes (`Emarsys.trackCustomEvent`). */
internal data class EventPayload(val name: String, val attributes: Map<String, String>) {

    companion object {
        const val ENTER_EVENT_NAME: String = "eventhub_geofence_enter"
        const val EXIT_EVENT_NAME: String = "eventhub_geofence_exit"
        const val VISITED_EVENT_NAME: String = "eventhub_place_visited"

        /** The four attributes every event carries (spec §5). */
        fun attributes(place: Place): Map<String, String> = mapOf(
            "place_id" to place.key.placeId,
            "place_slug" to place.slug,
            "place_name" to place.name,
            "app_id" to place.key.appId,
        )

        fun enter(place: Place): EventPayload = EventPayload(ENTER_EVENT_NAME, attributes(place))

        fun exit(place: Place): EventPayload = EventPayload(EXIT_EVENT_NAME, attributes(place))

        fun visited(place: Place): EventPayload = EventPayload(VISITED_EVENT_NAME, attributes(place))
    }
}

/** What one port call sends and how it leaves the record. */
internal data class VisitedDecision(
    val events: List<EventPayload>,
    /** The record after the call (pruned), or `null` when the call changes nothing. */
    val record: VisitedRecord?,
)

/**
 * The visited-record rule with retention window R (spec §5, Phase 9 decision 6).
 *
 * - A real enter sends `eventhub_geofence_enter`, then `eventhub_place_visited` **always**.
 * - An initial-state enter sends `eventhub_place_visited` only when the place is *due*.
 * - A real exit sends `eventhub_geofence_exit`, then `eventhub_place_visited` when due (F2).
 * - An initial-state exit sends `eventhub_place_visited` when due (F2), nothing else.
 * - `syncOccupancy` sends `eventhub_place_visited` for every due place in `inside`, never an enter.
 *
 * *Due* = no entry for the place, or the entry is older than R (`now − lastSentAt > R`). Every
 * visited send records `lastSentAt = now`; every write prunes entries older than R, and a sync that
 * sends nothing (an empty `inside` too) still writes the pruned record when an entry expired.
 */
internal class VisitedRule(retentionDays: Int) {

    /** R in days, at least 1 (values below 1 clamp to 1). */
    val retentionDays: Int = maxOf(1, retentionDays)

    val retention: Duration = Duration.ofDays(this.retentionDays.toLong())

    fun isDue(lastSentAt: Instant?, now: Instant): Boolean =
        lastSentAt == null || Duration.between(lastSentAt, now) > retention

    /** The record without entries older than R. */
    fun pruned(record: VisitedRecord, now: Instant): VisitedRecord =
        record.filterValues { !isDue(it, now) }

    /** The decision for one transition. */
    fun decision(event: GeofenceEvent, record: VisitedRecord, now: Instant): VisitedDecision {
        val place = event.place
        val due = isDue(record[place.key], now)
        val events = mutableListOf<EventPayload>()
        val sendsVisited = when (event.transition) {
            Transition.ENTER -> {
                if (!event.isInitialState) events += EventPayload.enter(place)
                !event.isInitialState || due
            }
            Transition.EXIT -> {
                if (!event.isInitialState) events += EventPayload.exit(place)
                due
            }
        }
        if (!sendsVisited) return VisitedDecision(events, record = null)
        events += EventPayload.visited(place)
        return VisitedDecision(events, record = pruned(record + (place.key to now), now))
    }

    /** The decision for one `syncOccupancy` (the visit-state half only, spec §2.2). */
    fun decisionForSync(inside: List<Place>, record: VisitedRecord, now: Instant): VisitedDecision {
        val updated = record.toMutableMap()
        val events = mutableListOf<EventPayload>()
        for (place in inside) {
            if (isDue(updated[place.key], now)) {
                events += EventPayload.visited(place)
                updated[place.key] = now
            }
        }
        val prunedRecord = pruned(updated, now)
        if (events.isEmpty()) {
            // Nothing to send: write only when the prune removed an expired entry.
            return VisitedDecision(emptyList(), record = if (prunedRecord == record) null else prunedRecord)
        }
        return VisitedDecision(events, record = prunedRecord)
    }
}
