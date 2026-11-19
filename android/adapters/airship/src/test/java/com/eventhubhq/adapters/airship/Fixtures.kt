// Shared test values for the Airship adapter suites (EH-2526 Phase 8) — the iOS `Fixtures`.
package com.eventhubhq.adapters.airship

import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import com.eventhubhq.core.port.PlaceKey
import com.eventhubhq.core.port.Transition
import java.time.Instant

internal object Fixtures {
    const val APP_ID: String = "pgaa2026"

    val T0: Instant = Instant.ofEpochSecond(1_800_000_000)

    fun place(placeId: String, slug: String, appId: String = APP_ID, name: String? = null): Place =
        Place(
            key = PlaceKey(appId = appId, placeId = placeId),
            slug = slug,
            name = name ?: slug.replaceFirstChar { it.uppercase() },
            partnerName = null,
        )

    val clubhouse: Place = place("12", slug = "clubhouse", name = "Clubhouse")
    val hole18: Place = place("7", slug = "hole_18_green", name = "Hole 18 Green") // slug with `_` (F7)
    val fanZone: Place = place("3", slug = "fan-zone", name = "Fan Zone")

    fun event(place: Place, transition: Transition, initial: Boolean = false, at: Instant = T0): GeofenceEvent =
        GeofenceEvent(place = place, transition = transition, isInitialState = initial, occurredAt = at)
}
