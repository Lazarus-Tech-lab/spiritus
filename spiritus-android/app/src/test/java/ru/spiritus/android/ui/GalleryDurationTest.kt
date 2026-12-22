package ru.spiritus.android.ui

import ru.spiritus.android.ui.chat.*

import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryDurationTest {
    @Test fun formatsMinutesAndSeconds() {
        assertEquals("0:05", formatGalleryDuration(5_000))
        assertEquals("1:05", formatGalleryDuration(65_000))
        assertEquals("1:00:00", formatGalleryDuration(3_600_000))
        assertEquals("0:00", formatGalleryDuration(-5))
    }
}
