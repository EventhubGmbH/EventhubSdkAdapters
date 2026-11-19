// EventhubEmarsysAdapter 2.0.0 — Emarsys Android 3.10.x / 3.11.x (not 3.11.1). Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The Eventhub SDK 2.0 engagement adapter for Emarsys (EH-2526 Phase 9; design spec §2.2, §5) — the
// twin of the iOS `EmarsysEngagementProvider`. The host owns Emarsys: it calls `Emarsys.setup`
// (before `Eventhub.configure`), sets the contact and handles push itself; this adapter only sends
// three custom events and keeps its visited record.
package com.eventhubhq.adapters.emarsys

import android.content.Context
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
 * The [EngagementProvider] for Emarsys. Pass it to `Eventhub.configure`, after `Emarsys.setup`:
 *
 * ```
 * Emarsys.setup(config)
 * Eventhub.configure(application, CoreOptions(engagement = EmarsysEngagementProvider(application, visitedRetentionDays = 30)))
 * ```
 *
 * What it does with Core's calls (spec §5): `eventhub_geofence_enter` / `eventhub_geofence_exit` for
 * observed crossings only, and `eventhub_place_visited` — on every observed enter, and otherwise
 * (initial-state events, exits, `syncOccupancy`) only when the place's last visited send is older
 * than `visitedRetentionDays`. Every event carries `place_id`, `place_slug`, `place_name`, `app_id`.
 * Segment on "has `eventhub_place_visited` … in the last R days"; trigger automations on
 * `eventhub_geofence_enter` only. [identity] is always `null`: Emarsys exposes no install id.
 * Readiness is by host ordering (`Emarsys.setup` first). A call Emarsys rejects (before its setup
 * it throws on Android) leaves the visited record as it was, so the next sync or transition after
 * `Emarsys.setup` sends `eventhub_place_visited`; the rejected enter / exit events are lost — the
 * adapter neither queues nor retries (README; Ben's decision C).
 */
public class EmarsysEngagementProvider internal constructor(
    visitedRetentionDays: Int,
    private val gateway: EmarsysGateway,
    private val store: VisitedRecordStore,
    private val now: () -> Instant,
) : EngagementProvider {

    /**
     * The adapter for the host's Emarsys SDK (`Emarsys.setup` is the host's job, before
     * `Eventhub.configure`).
     *
     * @param context Any context; the adapter keeps only what the application context opens (its
     *   preferences file), so `reset()` can clear the visited record even in a process where Core
     *   never started the adapter.
     * @param visitedRetentionDays R — how long one `eventhub_place_visited` keeps a place "visited"
     *   before a restart, a sync or an exit inside it sends it again. Set it to at most Emarsys's
     *   event retention and filter the segment on "in the last R days". Values below 1 are treated
     *   as 1.
     */
    public constructor(context: Context, visitedRetentionDays: Int) : this(
        visitedRetentionDays,
        LiveEmarsysGateway(),
        SharedPreferencesVisitedRecordStore(context.applicationContext),
        Instant::now,
    )

    private val rule = VisitedRule(visitedRetentionDays)

    private val identityState = MutableStateFlow<EngagementIdentity?>(null)

    private var consent: Boolean? = null

    /**
     * Bumped by `cancelPending()` (and so by `stop()` / `reset()`), as the port requires. Emarsys
     * readiness is by host ordering, so the adapter holds no queue and nothing reads the generation
     * for delivery (decision 4).
     */
    internal var generation: Int = 0
        private set

    // region EngagementProvider

    /** Always `null` (replayed to every collector; never changes). */
    override val identity: StateFlow<EngagementIdentity?> = identityState.asStateFlow()

    /** Nothing to attach: the host's `Emarsys.setup` has already run (README). */
    override fun start() {}

    override fun setTrackingConsent(granted: Boolean?) {
        consent = granted
    }

    override fun onGeofence(event: GeofenceEvent) {
        val current = now()
        if (consent == false || Duration.between(event.occurredAt, current) > MAX_EVENT_AGE) return
        apply(rule.decision(event, store.read(), current))
    }

    /**
     * The visit-state half only (spec §2.2): `eventhub_place_visited` for every due place in
     * [inside]. There is no live state, so [retiredAppIds] has nothing to retire. Every sync — an
     * empty [inside] too — prunes record entries older than R.
     */
    override fun syncOccupancy(appId: String, inside: List<Place>, retiredAppIds: List<String>) {
        if (consent == false) return
        apply(rule.decisionForSync(inside, store.read(), now()))
    }

    /** Nothing is queued (readiness by host ordering); only the generation moves. */
    override fun cancelPending() {
        generation += 1
    }

    /**
     * Clears the visited record: the next visit, restart or sync inside a place sends
     * `eventhub_place_visited` again.
     */
    override fun reset() {
        cancelPending()
        store.clear()
    }

    /** Keeps the visited record; [identity] stays `null`. */
    override fun stop() {
        cancelPending()
    }

    // endregion

    /**
     * Sends the decision's events in order — every one is attempted — and writes its record only
     * when Emarsys accepted all of them (Ben's decision C): a rejected `eventhub_place_visited` must
     * not mark the place as visited for R days. A decision without events (a sync that only prunes)
     * writes as before.
     */
    private fun apply(decision: VisitedDecision) {
        var allAccepted = true
        decision.events.forEach { if (!gateway.track(it.name, it.attributes)) allAccepted = false }
        if (allAccepted) decision.record?.let(store::write)
    }

    internal companion object {
        /** Transitions older than this at delivery are dropped whole (port delivery contract). */
        val MAX_EVENT_AGE: Duration = Duration.ofMinutes(5)
    }
}
