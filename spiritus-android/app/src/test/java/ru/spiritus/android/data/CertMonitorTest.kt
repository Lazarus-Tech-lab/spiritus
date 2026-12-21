package ru.spiritus.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Самоподписанный сертификат сервера — штатный: первое подключение закрепляется молча (#236). */
class CertMonitorTest {
    private val m = CertMonitor()

    @Test fun firstConnectionPinsSilently() =
        assertEquals(CertMonitor.Decision.PIN_FIRST, m.decide(null, "AA:BB"))

    @Test fun matchingPinPasses() =
        assertEquals(CertMonitor.Decision.PINNED_OK, m.decide("aa:bb", "AA:BB"))

    @Test fun mismatchStillRejected() =
        assertEquals(CertMonitor.Decision.PIN_MISMATCH, m.decide("AA:BB", "CC:DD"))
}
