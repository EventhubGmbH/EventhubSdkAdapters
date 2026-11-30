// EventhubEmarsysAdapter 2.0.1 — Emarsys Android 3.10.x / 3.11.x (not 3.11.1). Copy-in source module.
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Eventhub GmbH
//
// The persistence seam of the adapter (EH-2526 Phase 9, decision 5): the visited record survives
// process restarts and `stop()`, and is cleared by `reset()`. The unit tests use an in-memory store;
// the production store is tested on a device (`org.json` is a stub on the JVM).
package com.eventhubhq.adapters.emarsys

import android.content.Context
import android.content.SharedPreferences
import com.eventhubhq.core.port.PlaceKey
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Persistence of the visited record (`PlaceKey → lastSentAt`). Called on the main thread. */
internal interface VisitedRecordStore {
    fun read(): VisitedRecord
    fun write(record: VisitedRecord)
    fun clear()
}

/**
 * The production store: the record as a JSON array `[{appId, placeId, lastSentAt}]` (the iOS shape;
 * `lastSentAt` as an ISO-8601 instant) under one versioned key in a preferences file of the
 * adapter's own. An unreadable value reads as an empty record (the next visit re-sends
 * `eventhub_place_visited`, which the rolling window tolerates). The record is kept in memory after
 * the first read; writes go to disk with `apply()`, never blocking the main thread.
 */
internal class SharedPreferencesVisitedRecordStore(private val preferences: SharedPreferences) : VisitedRecordStore {

    /** Opens the adapter's preferences file; keeps no reference to [context]. */
    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    private var cached: VisitedRecord? = null

    override fun read(): VisitedRecord = cached ?: decode(preferences).also { cached = it }

    override fun write(record: VisitedRecord) {
        cached = record
        val entries = JSONArray()
        record.entries
            .sortedWith(compareBy({ it.key.appId }, { it.key.placeId }))
            .forEach { (key, lastSentAt) ->
                entries.put(
                    JSONObject()
                        .put("appId", key.appId)
                        .put("placeId", key.placeId)
                        .put("lastSentAt", lastSentAt.toString()),
                )
            }
        preferences.edit().putString(KEY, entries.toString()).apply()
    }

    override fun clear() {
        cached = emptyMap()
        preferences.edit().remove(KEY).apply()
    }

    internal companion object {
        const val FILE_NAME: String = "eventhub-emarsys-adapter"
        const val KEY: String = "eventhub.emarsys-adapter.visited.v1"

        fun decode(preferences: SharedPreferences): VisitedRecord = try {
            val json = preferences.getString(KEY, null)
            if (json == null) {
                emptyMap()
            } else {
                val entries = JSONArray(json)
                (0 until entries.length()).associate { index ->
                    val entry = entries.getJSONObject(index)
                    PlaceKey(appId = entry.getString("appId"), placeId = entry.getString("placeId")) to
                        Instant.parse(entry.getString("lastSentAt"))
                }
            }
        } catch (unreadable: Exception) {
            // Not JSON, the wrong shape, a non-string value under the key or an unparsable instant.
            emptyMap()
        }
    }
}
