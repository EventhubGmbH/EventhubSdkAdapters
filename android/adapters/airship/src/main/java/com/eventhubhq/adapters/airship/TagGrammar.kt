// EventhubAirshipAdapter 2.0.1 — Airship Android 19.x / 20.x / 21.x. Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The pure half of the adapter (EH-2526 Phase 8.3): the 1.x tag grammar, the occupancy diff and
// the custom-event payloads. No Airship import — plain values, unit-tested on the JVM.
package com.eventhubhq.adapters.airship

import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import com.eventhubhq.core.port.Transition

/**
 * The 1.x Airship tag names (`AirshipInteractor.kt`, spec §2.2 / SP4), unchanged in 2.0:
 * - permanent ("ever visited") tag `<slug>_<placeId>_<appId>`, never removed by the adapter;
 * - live ("currently inside") tag `live_<slug>_<placeId>_<appId>`.
 *
 * A slug may itself contain `_`, so tags are read from the right (F7). The adapter only ever asks
 * "is this a live tag of app X?", so matching anchors on the known `appId` (an `appId` containing
 * `_` works too); the place id is the segment right before it, the slug everything between.
 */
internal object TagGrammar {

    const val LIVE_PREFIX: String = "live_"

    /** `<slug>_<placeId>_<appId>` — the place's own `appId` (its [com.eventhubhq.core.port.PlaceKey]). */
    fun permanentTag(place: Place): String = "${place.slug}_${place.key.placeId}_${place.key.appId}"

    /** `live_<slug>_<placeId>_<appId>`. */
    fun liveTag(place: Place): String = LIVE_PREFIX + permanentTag(place)

    /** Slug and place id of a live tag. */
    data class LiveTag(val slug: String, val placeId: String)

    /**
     * The slug and place id of [tag] if it is a live tag of [appId], else `null`. Permanent tags
     * (no `live_` prefix), live tags of another app and malformed tags (empty slug or place id)
     * are not live tags of [appId].
     */
    fun parseLiveTag(tag: String, appId: String): LiveTag? {
        if (appId.isEmpty() || !tag.startsWith(LIVE_PREFIX)) return null
        val body = tag.removePrefix(LIVE_PREFIX)
        val appSuffix = "_$appId"
        if (!body.endsWith(appSuffix)) return null
        val slugAndPlace = body.dropLast(appSuffix.length)
        val separator = slugAndPlace.lastIndexOf('_')
        if (separator < 0) return null
        val slug = slugAndPlace.substring(0, separator)
        val placeId = slugAndPlace.substring(separator + 1)
        if (slug.isEmpty() || placeId.isEmpty()) return null
        return LiveTag(slug, placeId)
    }

    fun isLiveTag(tag: String, appId: String): Boolean = parseLiveTag(tag, appId) != null
}

/** One atomic channel tag edit: removals and additions applied together (decision 5). */
internal data class TagEdit(val add: List<String>, val remove: List<String>) {

    val isEmpty: Boolean get() = add.isEmpty() && remove.isEmpty()

    companion object {
        val NONE: TagEdit = TagEdit(emptyList(), emptyList())
    }
}

/** `syncOccupancy` and the per-transition edit as pure functions (spec §2.2, §5). */
internal object OccupancyDiff {

    /**
     * The edit that makes the channel consistent with [inside]:
     * - adds every missing live and permanent tag of [inside] — only if [additionsAllowed]
     *   (consent `false` forbids additions; removals always apply);
     * - removes every live tag of [appId] or of a [retiredAppIds] entry that is not desired.
     *
     * Permanent tags and tags of any other app (or of no app) are never removed. Order is
     * deterministic: additions in [inside] order (live, then permanent), removals in
     * [currentTags] order.
     */
    fun edit(
        currentTags: List<String>,
        appId: String,
        inside: List<Place>,
        retiredAppIds: List<String>,
        additionsAllowed: Boolean,
    ): TagEdit {
        val current = currentTags.toSet()
        val desiredLive = inside.map(TagGrammar::liveTag).toSet()
        val scopedAppIds = listOf(appId) + retiredAppIds.filter { it != appId }

        val add = LinkedHashSet<String>()
        if (additionsAllowed) {
            for (place in inside) {
                for (tag in listOf(TagGrammar.liveTag(place), TagGrammar.permanentTag(place))) {
                    if (tag !in current) add += tag
                }
            }
        }

        val remove = LinkedHashSet<String>()
        for (tag in currentTags) {
            if (tag in desiredLive) continue
            if (scopedAppIds.any { TagGrammar.isLiveTag(tag, it) }) remove += tag
        }
        return TagEdit(add.toList(), remove.toList())
    }

    /**
     * The tag edit of one transition (1.x `trackGeofenceEvent`): an enter adds the permanent and
     * the live tag; an exit stamps the permanent tag too (F2: a real exit proves a visit whose
     * enter was dropped) and removes the live tag. Same for `isInitialState` events.
     */
    fun edit(event: GeofenceEvent): TagEdit {
        val permanent = TagGrammar.permanentTag(event.place)
        val live = TagGrammar.liveTag(event.place)
        return when (event.transition) {
            Transition.ENTER -> TagEdit(add = listOf(permanent, live), remove = emptyList())
            Transition.EXIT -> TagEdit(add = listOf(permanent), remove = listOf(live))
        }
    }
}

/**
 * An Airship custom event as 1.x sent it: `eventhub_custom_entry_event` /
 * `eventhub_custom_exit_event` with the string properties `placeName`, `placeSlug`, `placeId`.
 */
internal data class CustomEventPayload(val name: String, val properties: Map<String, String>) {

    companion object {
        const val ENTRY_EVENT_NAME: String = "eventhub_custom_entry_event"
        const val EXIT_EVENT_NAME: String = "eventhub_custom_exit_event"

        /** `null` for `isInitialState` events: reconciliation never fires an automation (§2.2). */
        fun forTransition(event: GeofenceEvent): CustomEventPayload? {
            if (event.isInitialState) return null
            return CustomEventPayload(
                name = when (event.transition) {
                    Transition.ENTER -> ENTRY_EVENT_NAME
                    Transition.EXIT -> EXIT_EVENT_NAME
                },
                properties = mapOf(
                    "placeName" to event.place.name,
                    "placeSlug" to event.place.slug,
                    "placeId" to event.place.key.placeId,
                ),
            )
        }
    }
}
