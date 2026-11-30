// EventhubEmarsysAdapter 2.0.1 — Emarsys Android 3.10.x / 3.11.x (not 3.11.1). Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The seam between the adapter's logic and the Emarsys SDK (EH-2526 Phase 9, decision 5). No Emarsys
// import here: `LiveEmarsysGateway.kt` is the only file of the adapter that touches the Emarsys SDK;
// the tests drive a fake.
package com.eventhubhq.adapters.emarsys

/** What the adapter needs from Emarsys, and nothing more. Called on the main thread (port rule). */
internal interface EmarsysGateway {
    /**
     * Records an Emarsys custom event with string attributes. Never throws. Returns whether Emarsys
     * accepted the call (`false` when it rejected it, e.g. before `Emarsys.setup`) — Ben's decision C:
     * a rejected decision does not mark its place as visited.
     */
    fun track(eventName: String, attributes: Map<String, String>): Boolean
}
