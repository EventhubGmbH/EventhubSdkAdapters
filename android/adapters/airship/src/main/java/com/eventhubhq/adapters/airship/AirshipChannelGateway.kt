// EventhubAirshipAdapter 2.0.1 — Airship Android 19.x / 20.x / 21.x. Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The seam between the adapter's logic and the Airship SDK (EH-2526 Phase 8, decision 4).
// `LiveAirshipGateway` and the per-family `AirshipEntryPoint` (src/airship19 or src/airship20) are
// the only Airship users in the adapter; the tests drive a fake. The adapter never calls
// `takeOff`, never enables push and never touches `privacyManager`.
package com.eventhubhq.adapters.airship

/** What the adapter needs from Airship, and nothing more. */
internal interface AirshipChannelGateway {

    /** `true` once the host's `takeOff` has completed (`Airship.isFlying` / `UAirship.isFlying()`). */
    val isReady: Boolean

    /**
     * Runs [callback] on the main thread when Airship is ready — soon if it already is. Never
     * touches the Airship instance before that (`takeOff` is asynchronous on Android, finding 6).
     */
    fun onReady(callback: () -> Unit)

    /** The channel id, `null` until the channel exists. Only valid while ready. */
    val channelId: String?

    /**
     * Calls [listener] with every later channel id, on any thread. Only valid while ready.
     * The returned handle removes the listener.
     */
    fun addChannelIdListener(listener: (String) -> Unit): Subscription

    /** The channel's locally readable tag set. Only valid while ready. */
    val tags: List<String>

    /** One atomic tag edit: removals and additions applied together. Only valid while ready. */
    fun editTags(add: List<String>, remove: List<String>)

    /** Records an Airship custom event with string properties. Only valid while ready. */
    fun track(eventName: String, properties: Map<String, String>)

    fun interface Subscription {
        fun cancel()
    }
}
