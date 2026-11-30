// EventhubEmarsysAdapter 2.0.1 — Emarsys Android 3.10.x / 3.11.x (not 3.11.1). Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The production `EmarsysGateway` (EH-2526 Phase 9, decisions 4 + 5): the only code in the adapter
// that touches `com.emarsys`. The adapter never calls `Emarsys.setup`, `setContact` /
// `clearContact`, push or any geofence API.
package com.eventhubhq.adapters.emarsys

import android.util.Log
import com.emarsys.Emarsys
import java.util.concurrent.ConcurrentHashMap

/**
 * The gateway over the host-initialised Emarsys SDK. On Android a call before `Emarsys.setup`
 * **throws** `IllegalStateException` on the calling thread (measured in Phase 9.2; iOS drops it
 * silently): the gateway catches it, drops the event, reports `false` (the provider then leaves the
 * visited record as it was) and writes one Logcat warning per process and exception class — an
 * exception never leaves the adapter. The host must call `Emarsys.setup` before
 * `Eventhub.configure` (README). No completion listener is passed: Emarsys persists and retries
 * accepted events itself, and the adapter has nothing to do with the delivery result.
 */
internal class LiveEmarsysGateway : EmarsysGateway {

    override fun track(eventName: String, attributes: Map<String, String>): Boolean {
        return try {
            Emarsys.trackCustomEvent(eventName, attributes, null)
            true
        } catch (failure: Exception) {
            // Class name only: Emarsys's messages are not ours to forward.
            val kind = failure.javaClass.name
            if (warned.add(kind)) {
                Log.w(
                    TAG,
                    "Emarsys rejected a custom event ($kind); events are dropped while it fails. " +
                        "Call Emarsys.setup before Eventhub.configure.",
                )
            }
            false
        }
    }

    internal companion object {
        const val TAG: String = "EventhubEmarsys"

        /** Exception classes already reported in this process (one warning each). */
        val warned: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
