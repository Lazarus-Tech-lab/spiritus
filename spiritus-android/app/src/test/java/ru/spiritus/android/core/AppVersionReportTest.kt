package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionReportTest {
    @Test fun firstTimeReports() = assertTrue(AppVersionReport.shouldReport("u1", "1.2.3", null))

    @Test fun sameVersionSkips() =
        assertFalse(AppVersionReport.shouldReport("u1", "1.2.3", AppVersionReport.marker("u1", "1.2.3")))

    @Test fun newVersionReports() =
        assertTrue(AppVersionReport.shouldReport("u1", "1.2.4", AppVersionReport.marker("u1", "1.2.3")))

    @Test fun otherAccountReports() =
        assertTrue(AppVersionReport.shouldReport("u2", "1.2.3", AppVersionReport.marker("u1", "1.2.3")))

    @Test fun noUserOrVersionSkips() {
        assertFalse(AppVersionReport.shouldReport(null, "1.2.3", null))
        assertFalse(AppVersionReport.shouldReport("u1", " ", null))
    }

    @Test fun markerFormat() = assertEquals("u1|1.0", AppVersionReport.marker("u1", "1.0"))
}
