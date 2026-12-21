package ru.spiritus.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CertMonitorTest {
    private val m = CertMonitor()

    @Test fun firstConnectionNeedsConfirmation() =
        assertEquals(CertMonitor.Decision.NEEDS_CONFIRMATION, m.decide(null, "AA:BB"))

    @Test fun matchingPinPasses() =
        assertEquals(CertMonitor.Decision.PINNED_OK, m.decide("aa:bb", "AA:BB"))

    @Test fun mismatchStillRejected() =
        assertEquals(CertMonitor.Decision.PIN_MISMATCH, m.decide("AA:BB", "CC:DD"))

    @Test fun confirmSavesPinAndClearsPending() {
        val info = CertMonitor.CertInfo("example.org", 443, "CN=x", "CN=x", 0, 0, "AA:BB", emptySet())
        m.confirmPending(info)
        assertEquals(true, m.hasPin("https://example.org/api"))
        assertNull(m.pendingConfirmation.value)
    }
}
