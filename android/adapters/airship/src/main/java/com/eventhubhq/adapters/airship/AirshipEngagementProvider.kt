// EventhubAirshipAdapter 2.0.1 — Airship Android 19.x / 20.x / 21.x. Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The Eventhub SDK 2.0 engagement adapter for Airship (EH-2526 Phase 8; design spec §2.2, §5).
// The host owns Airship: it calls `takeOff` and enables push itself; this adapter only attaches
// to the running instance — tags, custom events and the channel id.
package com.eventhubhq.adapters.airship

import com.eventhubhq.core.port.EngagementIdentity
import com.eventhubhq.core.port.EngagementProvider
import com.eventhubhq.core.port.GeofenceEvent
import com.eventhubhq.core.port.Place
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration
import java.time.Instant

/**
 * The [EngagementProvider] for Airship. Pass it to `Eventhub.configure`:
 *
 * ```
 * Eventhub.configure(application, CoreOptions(engagement = AirshipEngagementProvider()))
 * ```
 *
 * What it does with Core's calls (spec §5): place tags `<slug>_<placeId>_<appId>` ("ever
 * visited", never removed) and `live_<slug>_<placeId>_<appId>` ("currently inside", converged by
 * `syncOccupancy` from the channel's own tag set), custom events `eventhub_custom_entry_event` /
 * `eventhub_custom_exit_event` for observed crossings only, and the channel id as [identity].
 *
 * `takeOff` is asynchronous on Android, so Core's first calls normally arrive before Airship is
 * ready. That work is held in memory (transitions: at most 50, oldest dropped; state: only the
 * latest `syncOccupancy`) and delivered when Airship reports ready. Every port call is made on the
 * main thread (the port's threading rule); only the channel-id listener may call from any thread.
 */
public class AirshipEngagementProvider internal constructor(
    private val gateway: AirshipChannelGateway,
    private val now: () -> Instant,
) : EngagementProvider {

    /** The adapter for the host's Airship instance (`takeOff` is the host's job). */
    public constructor() : this(LiveAirshipGateway(), Instant::now)

    private class OccupancySync(val appId: String, val inside: List<Place>, val retiredAppIds: List<String>)

    private val identityState = MutableStateFlow<EngagementIdentity?>(null)

    private var consent: Boolean? = null

    /** Transitions held until Airship is ready (cap 50, oldest dropped). */
    private val queue = ArrayDeque<GeofenceEvent>()

    /**
     * The latest state work; superseded by every `syncOccupancy`, kept by `cancelPending()` /
     * `stop()` (F1), applied first when Airship becomes ready.
     */
    private var pendingSync: OccupancySync? = null

    /** Bumped by `cancelPending()` (and so by `stop()` / `reset()`): older readiness work does nothing. */
    private var generation = 0
    private var scheduledGeneration: Int? = null

    private var isStarted = false

    /**
     * The identity's own token (rev-14 note 3), bumped by `start()` / `stop()`: an attach or a
     * channel-id emission of an earlier start does nothing. Guarded by [identityLock] because the
     * channel-id listener may call from any thread.
     */
    private var lifecycle = 0
    private var channelIdSubscription: AirshipChannelGateway.Subscription? = null
    private val identityLock = Any()

    // region EngagementProvider

    /**
     * The Airship channel id as `EngagementIdentity(provider = "airship", id = <channel id>)`;
     * `null` until known and again after [stop]. Replays the current value to every collector.
     */
    override val identity: StateFlow<EngagementIdentity?> = identityState.asStateFlow()

    /** Attaches the identity once Airship is ready. */
    override fun start() {
        if (isStarted) return
        isStarted = true
        val attached = synchronized(identityLock) { ++lifecycle }
        gateway.onReady {
            if (isStarted && synchronized(identityLock) { lifecycle == attached }) attachIdentity(attached)
        }
    }

    override fun setTrackingConsent(granted: Boolean?) {
        consent = granted
        if (granted == false) queue.clear() // queued transitions are never forwarded under consent false
    }

    override fun onGeofence(event: GeofenceEvent) {
        if (consent == false) return
        if (gateway.isReady) {
            deliverPending()
            deliver(event)
            return
        }
        queue.addLast(event)
        while (queue.size > QUEUE_CAPACITY) queue.removeFirst()
        scheduleDelivery()
    }

    override fun syncOccupancy(appId: String, inside: List<Place>, retiredAppIds: List<String>) {
        pendingSync = OccupancySync(appId, inside, retiredAppIds)
        if (gateway.isReady) deliverPending() else scheduleDelivery()
    }

    override fun cancelPending() {
        queue.clear()
        generation += 1
        scheduleDelivery() // the pending sync survives and needs a current-generation callback
    }

    /**
     * Airship's tags belong to the host's channel, so there is no install-level record to clear:
     * only the transition queue goes.
     */
    override fun reset() {
        cancelPending()
    }

    override fun stop() {
        cancelPending()
        isStarted = false
        synchronized(identityLock) {
            lifecycle += 1
            channelIdSubscription?.cancel()
            channelIdSubscription = null
            identityState.value = null
        }
    }

    // endregion

    // region Delivery

    private fun scheduleDelivery() {
        if ((pendingSync == null && queue.isEmpty()) || scheduledGeneration == generation) return
        val scheduled = generation
        scheduledGeneration = scheduled
        gateway.onReady {
            if (generation == scheduled) {
                scheduledGeneration = null
                deliverPending()
            }
        }
    }

    /** The latest sync first, then the held transitions in order. */
    private fun deliverPending() {
        pendingSync?.let {
            pendingSync = null
            apply(it)
        }
        val held = queue.toList()
        queue.clear()
        held.forEach(::deliver)
    }

    /** One `editTags` per sync, computed from the channel's tags at apply time (decision 5). */
    private fun apply(sync: OccupancySync) {
        val edit = OccupancyDiff.edit(
            currentTags = gateway.tags,
            appId = sync.appId,
            inside = sync.inside,
            retiredAppIds = sync.retiredAppIds,
            additionsAllowed = consent != false,
        )
        if (!edit.isEmpty) gateway.editTags(edit.add, edit.remove)
    }

    private fun deliver(event: GeofenceEvent) {
        if (consent == false || Duration.between(event.occurredAt, now()) > MAX_EVENT_AGE) return
        val edit = OccupancyDiff.edit(event)
        gateway.editTags(edit.add, edit.remove)
        CustomEventPayload.forTransition(event)?.let { gateway.track(it.name, it.properties) }
    }

    // endregion

    // region Identity

    /** Listens first, then publishes the current id, so no change between the two is lost. */
    private fun attachIdentity(token: Int) {
        val subscription = gateway.addChannelIdListener { publishCurrent(token) }
        synchronized(identityLock) {
            if (lifecycle != token) {
                subscription.cancel()
                return
            }
            channelIdSubscription?.cancel()
            channelIdSubscription = subscription
        }
        publishCurrent(token)
    }

    /**
     * Publishes the channel id as it is now (any thread). Re-reading the id instead of trusting the
     * listener's argument makes a late emission from another thread unable to overwrite a newer
     * id; a stale token (after `stop()`) publishes nothing. `MutableStateFlow` de-duplicates.
     */
    private fun publishCurrent(token: Int) {
        synchronized(identityLock) {
            if (lifecycle != token) return
            identityState.value = gateway.channelId?.let { EngagementIdentity(PROVIDER_NAME, it) }
        }
    }

    // endregion

    internal companion object {
        const val PROVIDER_NAME: String = "airship"
        const val QUEUE_CAPACITY: Int = 50
        val MAX_EVENT_AGE: Duration = Duration.ofMinutes(5)
    }
}
