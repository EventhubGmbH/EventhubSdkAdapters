// Test doubles for the Emarsys adapter (EH-2526 Phase 9.4) — the iOS ones: a recording gateway, an
// in-memory visited-record store and a settable clock. Nothing here talks to Emarsys.
package com.eventhubhq.adapters.emarsys

import java.time.Duration
import java.time.Instant

/**
 * Records every `track` call in order — accepted or not. With [rejects] set it answers `false`, as
 * the live gateway does when Emarsys throws (before `Emarsys.setup`).
 */
internal class FakeEmarsysGateway : EmarsysGateway {

    /** When `true`, every call is recorded and reported as rejected. */
    var rejects: Boolean = false

    data class Call(val name: String, val attributes: Map<String, String>)

    private val recorded = mutableListOf<Call>()

    val calls: List<Call> get() = recorded.toList()

    val names: List<String> get() = recorded.map { it.name }

    override fun track(eventName: String, attributes: Map<String, String>): Boolean {
        recorded += Call(eventName, attributes)
        return !rejects
    }

    fun clearCalls() = recorded.clear()
}

/** The visited record in memory; survives "restarts" by being handed to a new provider instance. */
internal class InMemoryVisitedRecordStore(var record: VisitedRecord = emptyMap()) : VisitedRecordStore {

    var writes: Int = 0
        private set

    override fun read(): VisitedRecord = record

    override fun write(record: VisitedRecord) {
        this.record = record
        writes += 1
    }

    override fun clear() {
        record = emptyMap()
    }
}

/** A clock the tests move by hand. */
internal class TestClock(var now: Instant = Fixtures.T0) {
    fun advance(by: Duration) {
        now += by
    }
}
