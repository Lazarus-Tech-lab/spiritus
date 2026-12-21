package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTrimTest {
    @Test fun clampsToDuration() = assertEquals(0L to 10_000L, VideoTrim.clampRange(-5, 20_000, 10_000))
    @Test fun swapsReversed() = assertEquals(2_000L to 8_000L, VideoTrim.clampRange(8_000, 2_000, 10_000))
    @Test fun enforcesMinLength() = assertEquals(9_000L to 10_000L, VideoTrim.clampRange(9_800, 9_900, 10_000))
    @Test fun fullRange() {
        assertTrue(VideoTrim.isFullRange(0, 10_000, 10_000))
        assertFalse(VideoTrim.isFullRange(500, 10_000, 10_000))
    }
}
