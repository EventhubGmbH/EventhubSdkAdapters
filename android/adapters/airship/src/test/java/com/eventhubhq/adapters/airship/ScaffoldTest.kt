// EH-2526 Phase 8.2 / 8.4: Core's port, the Airship line under test and the adapter module link into
// one unit-test classpath, with the entry point of the right API family. No Airship instance, no
// `takeOff`.
package com.eventhubhq.adapters.airship

import com.eventhubhq.core.port.EngagementProvider
import com.eventhubhq.core.port.NoopEngagementProvider
import com.urbanairship.analytics.CustomEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaffoldTest {

    @Test
    fun `Core's port and Airship link together`() {
        val provider: EngagementProvider = NoopEngagementProvider()
        assertTrue(provider is NoopEngagementProvider)
        assertEquals("CustomEvent", CustomEvent::class.java.simpleName)
        assertEquals("2.0.0", AdapterInfo.VERSION)
        assertEquals(listOf(19, 20, 21), AdapterInfo.SUPPORTED_AIRSHIP_MAJORS)
    }

    @Test
    fun `the family folder of the stated Airship version is compiled`() {
        assertEquals(System.getProperty("eventhub.airshipFamily"), "airship${AirshipEntryPoint.API_FAMILY}")
    }
}
