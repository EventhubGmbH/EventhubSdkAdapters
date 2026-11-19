// EventhubAirshipAdapter 2.0.0 — the Airship 19.x entry point. Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// Compiled only for Airship 19.x (chosen by the module's build file from `eventhubAirshipVersion`): Airship
// 19 has the shared instance `UAirship.shared()` and no `Airship` object; Airship 20 deprecates
// `UAirship` as a whole (EH-2526 Phase 8.2), so 20.x and 21.x compile src/airship20 instead.
package com.eventhubhq.adapters.airship

import android.os.Looper
import com.urbanairship.UAirship
import com.urbanairship.channel.AirshipChannel

internal object AirshipEntryPoint {

    /** The Airship API family this file is written against. */
    const val API_FAMILY: Int = 19

    val isFlying: Boolean get() = UAirship.isFlying()

    /** Registers [callback] for when `takeOff` completes; delivered on the main looper. */
    fun onReady(callback: () -> Unit) {
        UAirship.shared(Looper.getMainLooper()) { callback() }
    }

    /** Only valid while [isFlying]: `UAirship.shared()` throws before `takeOff`. */
    val channel: AirshipChannel get() = UAirship.shared().channel
}
