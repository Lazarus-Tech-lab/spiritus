package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoTuningTest {
    @Test fun noMinBitrateButMaxAndFps() {
        val t = videoEncodingTuning()
        assertNull(t.minBitrateBps)
        assertEquals(1_500_000, t.maxBitrateBps)
        assertEquals(30, t.maxFramerate)
    }
}
