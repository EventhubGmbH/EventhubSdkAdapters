// EventhubAirshipAdapter 2.0.0 — the Eventhub SDK 2.0 engagement adapter for Airship (Android).
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
// Supported: Airship Android 19.x, 20.x and 21.x (tested 19.13.10, 20.12.3, 21.1.0), minSdk 26.
// Copy-in source module: include this folder as a Gradle module of your app (see the README).
// Depends on Eventhub Core and urbanairship-core only.
package com.eventhubhq.adapters.airship

/** Version facts of this copy-in adapter (stamped at release; see the README). */
internal object AdapterInfo {
    /** The adapter version; equals the Eventhub SDK release it was copied from. */
    const val VERSION: String = "2.0.0"

    /** The Airship majors this source is tested against. */
    val SUPPORTED_AIRSHIP_MAJORS: List<Int> = listOf(19, 20, 21)
}
