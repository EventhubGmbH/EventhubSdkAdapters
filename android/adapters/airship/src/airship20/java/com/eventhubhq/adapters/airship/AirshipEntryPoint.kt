// EventhubAirshipAdapter 2.0.1 — the Airship 20.x / 21.x entry point. Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// Compiled for Airship 20.x and 21.x (chosen from `eventhubAirshipVersion`; see the module's build
// file): the static `Airship` object. Airship 19 has no `Airship` object, so 19.x compiles
// src/airship19 instead (EH-2526 Phase 8.2).
package com.eventhubhq.adapters.airship

import com.urbanairship.Airship
import com.urbanairship.channel.AirshipChannel

internal object AirshipEntryPoint {

    /** The Airship API family this file is written against (20.x and 21.x). */
    const val API_FAMILY: Int = 20

    val isFlying: Boolean get() = Airship.isFlying

    /** Registers [callback] for when `takeOff` completes (the gateway hops to the main thread). */
    fun onReady(callback: () -> Unit) {
        Airship.onReady(Airship.OnReadyCallback { callback() })
    }

    /** Only valid while [isFlying]. */
    val channel: AirshipChannel get() = Airship.channel
}
