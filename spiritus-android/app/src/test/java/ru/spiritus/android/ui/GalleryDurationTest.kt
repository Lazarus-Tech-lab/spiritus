package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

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
