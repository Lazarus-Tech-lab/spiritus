package ru.spiritus.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Логика докачки APK (#597). */
class UpdateDownloadLogicTest {
    @Test fun resumeFromPartSize() {
        assertEquals(0L, UpdateDownloadLogic.resumeFrom(0))
        assertEquals(1234L, UpdateDownloadLogic.resumeFrom(1234))
        assertEquals(0L, UpdateDownloadLogic.resumeFrom(-5))
    }

    @Test fun parsesContentRange() {
        assertEquals(UpdateDownloadLogic.ContentRange(100, 199, 200), UpdateDownloadLogic.parseContentRange("bytes 100-199/200"))
        assertEquals(UpdateDownloadLogic.ContentRange(100, 199, null), UpdateDownloadLogic.parseContentRange("bytes 100-199/*"))
        assertNull(UpdateDownloadLogic.parseContentRange("bytes */200"))
        assertNull(UpdateDownloadLogic.parseContentRange(null))
        assertNull(UpdateDownloadLogic.parseContentRange("garbage"))
    }

    @Test fun appendOnlyOnMatching206() {
        assertEquals(100L, UpdateDownloadLogic.appendOffset(100, 206, "bytes 100-199/200"))
        assertEquals(0L, UpdateDownloadLogic.appendOffset(100, 206, "bytes 50-199/200"))
        assertEquals(0L, UpdateDownloadLogic.appendOffset(100, 206, null))
        assertEquals(0L, UpdateDownloadLogic.appendOffset(100, 200, null))
        assertEquals(0L, UpdateDownloadLogic.appendOffset(0, 206, "bytes 0-9/10"))
    }

    @Test fun expectedTotalFallsBackToReleaseSize() {
        assertEquals(200L, UpdateDownloadLogic.expectedTotal(100, 100, 999))
        assertEquals(999L, UpdateDownloadLogic.expectedTotal(0, -1, 999))
    }

    @Test fun completeOnlyOnExactSize() {
        assertTrue(UpdateDownloadLogic.isComplete(200, 200))
        assertFalse(UpdateDownloadLogic.isComplete(199, 200))
        assertFalse(UpdateDownloadLogic.isComplete(201, 200))
        assertFalse(UpdateDownloadLogic.isComplete(200, 0))
    }

    @Test fun names() {
        assertEquals("spiritus-1.2.0-3.apk", UpdateDownloadLogic.targetName("1.2.0", 3))
        assertEquals("spiritus-1.2.0-3.apk.part", UpdateDownloadLogic.partName("1.2.0", 3))
        assertEquals(3, UpdateDownloadLogic.fileVersionCode("spiritus-1.2.0-3.apk.part"))
        assertEquals(3, UpdateDownloadLogic.fileVersionCode("spiritus-1.2.0-3.apk"))
        assertNull(UpdateDownloadLogic.fileVersionCode("other.apk"))
    }

    @Test fun staleByVersionCode() {
        assertTrue(UpdateDownloadLogic.isStale(5, 5))
        assertTrue(UpdateDownloadLogic.isStale(4, 5))
        assertFalse(UpdateDownloadLogic.isStale(6, 5))
    }
}
