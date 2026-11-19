// EventhubEmarsysAdapter 2.0.0 — the Eventhub SDK 2.0 engagement adapter for Emarsys (Android).
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
// Supported: Emarsys Android 3.10.x and 3.11.x except 3.11.1 (tested 3.10.2, 3.11.4), minSdk 26.
// Copy-in source module: include this folder as a Gradle module of your app (see the README).
// Depends on Eventhub Core and the Emarsys SDK (emarsys-sdk) only.
package com.eventhubhq.adapters.emarsys

/** Version facts of this copy-in adapter (stamped at release; see the README). */
internal object AdapterInfo {
    /** The adapter version; equals the Eventhub SDK release it was copied from. */
    const val VERSION: String = "2.0.0"

    /** The Emarsys lines (`major.minor`) this source is tested against. */
    val SUPPORTED_EMARSYS_LINES: List<String> = listOf("3.10", "3.11")

    /** Versions inside a supported line that are refused (a known setup crash). */
    val REFUSED_EMARSYS_VERSIONS: List<String> = listOf("3.11.1")
}
