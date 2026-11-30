// EventhubAirshipAdapter 2.0.1 — Airship Android 19.x / 20.x / 21.x. Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The production `AirshipChannelGateway` (EH-2526 Phase 8, decision 4): with the per-family
// `AirshipEntryPoint` the only code in the adapter that touches `com.urbanairship`.
package com.eventhubhq.adapters.airship

import android.os.Handler
import android.os.Looper
import com.urbanairship.analytics.CustomEvent
import com.urbanairship.channel.AirshipChannelListener

/**
 * The production gateway over the host-initialised Airship instance. The entry point (the
 * shared instance on Airship 19, the static `Airship` object on 20 / 21) is [AirshipEntryPoint];
 * everything after it is the same API on all three majors. Every member but [isReady] and
 * [onReady] is called by the adapter only after readiness.
 */
internal class LiveAirshipGateway : AirshipChannelGateway {

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    override val isReady: Boolean get() = AirshipEntryPoint.isFlying

    override fun onReady(callback: () -> Unit) {
        AirshipEntryPoint.onReady {
            if (Looper.myLooper() == Looper.getMainLooper()) callback() else mainHandler.post(callback)
        }
    }

    override val channelId: String? get() = AirshipEntryPoint.channel.id

    override fun addChannelIdListener(listener: (String) -> Unit): AirshipChannelGateway.Subscription {
        val channel = AirshipEntryPoint.channel
        val airshipListener = AirshipChannelListener { channelId -> listener(channelId) }
        channel.addChannelListener(airshipListener)
        return AirshipChannelGateway.Subscription { channel.removeChannelListener(airshipListener) }
    }

    override val tags: List<String> get() = AirshipEntryPoint.channel.tags.toList()

    override fun editTags(add: List<String>, remove: List<String>) {
        AirshipEntryPoint.channel.editTags()
            .removeTags(remove.toSet())
            .addTags(add.toSet())
            .apply()
    }

    override fun track(eventName: String, properties: Map<String, String>) {
        val builder = CustomEvent.newBuilder(eventName)
        properties.toSortedMap().forEach { (key, value) -> builder.addProperty(key, value) }
        builder.build().track()
    }
}
