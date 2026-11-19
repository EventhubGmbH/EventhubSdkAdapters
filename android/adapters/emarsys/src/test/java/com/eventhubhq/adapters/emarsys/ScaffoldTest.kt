// EH-2526 Phase 9.2: Core's port, the Emarsys version under test and the adapter module link into one
// unit-test classpath. No `Emarsys.setup`, no application code.
package com.eventhubhq.adapters.emarsys

import com.emarsys.Emarsys
import com.eventhubhq.core.port.Transition
import com.eventhubhq.core.port.EngagementProvider
import com.eventhubhq.core.port.NoopEngagementProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaffoldTest {

    @Test
    fun `Core's port and Emarsys link together`() {
        val provider: EngagementProvider = NoopEngagementProvider()
        assertTrue(provider is NoopEngagementProvider)
        assertEquals("Emarsys", Emarsys::class.java.simpleName)
        assertEquals("2.0.0", AdapterInfo.VERSION)
        assertEquals(listOf("3.10", "3.11"), AdapterInfo.SUPPORTED_EMARSYS_LINES)
        assertEquals(listOf("3.11.1"), AdapterInfo.REFUSED_EMARSYS_VERSIONS)
    }

    @Test
    fun `the API family of the stated Emarsys version is compiled`() {
        assertEquals("emarsys3", System.getProperty("eventhub.emarsysFamily"))
    }

    /**
     * The fact behind decision 4, re-checked against every Emarsys version of the matrix (on the JVM;
     * `BeforeSetupSmokeTest` repeats it on a device): `trackCustomEvent` before `Emarsys.setup`
     * throws on Android, and the live gateway contains it and reports the rejection — so the
     * visited record stays untouched (Ben's decision C; iOS cannot see its silent drop and records
     * the send). `Emarsys.setup` is never called; no application code is involved.
     */
    @Test
    fun `the live gateway before Emarsys setup contains the exception and reports it, and the rejected visited send is not recorded`() {
        val raw = runCatching { Emarsys.trackCustomEvent(EventPayload.ENTER_EVENT_NAME, Fixtures.attributes(Fixtures.clubhouse), null) }
        assertTrue(raw.exceptionOrNull() is IllegalStateException)

        val gateway = LiveEmarsysGateway()
        assertFalse(gateway.track(EventPayload.ENTER_EVENT_NAME, Fixtures.attributes(Fixtures.clubhouse))) // no throw, rejected
        val store = InMemoryVisitedRecordStore()
        val provider = EmarsysEngagementProvider(1, gateway, store) { Fixtures.T0 }
        provider.setTrackingConsent(true)
        provider.onGeofence(Fixtures.event(Fixtures.clubhouse, Transition.ENTER, at = Fixtures.T0)) // both sends rejected
        assertEquals(emptyMap<Any, Any>(), store.record)
        assertEquals(0, store.writes)
        assertTrue(IllegalStateException::class.java.name in LiveEmarsysGateway.warned)
    }
}
