package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.MediaKind

/**
 * #24 (B11): автозагрузка медиа — политика Wi-Fi/мобильная сеть × фото/видео/файлы + лимит размера.
 */
class MediaAutoDownloadTest {

    @Test
    fun defaultDownloadsEverythingOnWifi() {
        val c = AutoDownloadConfig.DEFAULT
        assertTrue(c.allows(MediaKind.PHOTO, 1_000, isWifi = true))
        assertTrue(c.allows(MediaKind.VIDEO, 50_000_000, isWifi = true))
        assertTrue(c.allows(MediaKind.FILE, 5_000, isWifi = true))
    }

    @Test
    fun mobileDefaultsToPhotosOnly() {
        val c = AutoDownloadConfig.DEFAULT
        assertTrue(c.allows(MediaKind.PHOTO, 1_000, isWifi = false))
        assertFalse(c.allows(MediaKind.VIDEO, 1_000, isWifi = false))
        assertFalse(c.allows(MediaKind.FILE, 1_000, isWifi = false))
    }

    @Test
    fun limitAppliesIndependentlyOfNetwork() {
        val c = AutoDownloadConfig.DEFAULT.copy(limitMb = 5)
        val fiveMb = 5L * 1024 * 1024
        assertTrue(c.allows(MediaKind.PHOTO, fiveMb, isWifi = true))
        assertFalse(c.allows(MediaKind.PHOTO, fiveMb + 1, isWifi = true))
        assertFalse(c.allows(MediaKind.PHOTO, fiveMb + 1, isWifi = false))
    }

    @Test
    fun zeroLimitMeansNoLimit() {
        val c = AutoDownloadConfig.DEFAULT.copy(limitMb = 0)
        assertTrue(c.allows(MediaKind.FILE, 4L * 1024 * 1024 * 1024, isWifi = true))
    }

    @Test
    fun disabledKindIsNeverDownloaded() {
        val c = AutoDownloadConfig(wifi = emptySet(), mobile = emptySet(), limitMb = 100)
        assertFalse(c.allows(MediaKind.PHOTO, 1, isWifi = true))
        assertFalse(c.allows(MediaKind.PHOTO, 1, isWifi = false))
    }

    @Test
    fun withEnabledTogglesOnlyTheChosenNetwork() {
        val c = AutoDownloadConfig.DEFAULT.withEnabled(isWifi = false, kind = MediaKind.VIDEO, enabled = true)
        assertTrue(c.allows(MediaKind.VIDEO, 1, isWifi = false))
        assertTrue(c.allows(MediaKind.VIDEO, 1, isWifi = true))

        val off = c.withEnabled(isWifi = true, kind = MediaKind.VIDEO, enabled = false)
        assertFalse(off.allows(MediaKind.VIDEO, 1, isWifi = true))
        assertTrue(off.allows(MediaKind.VIDEO, 1, isWifi = false))
    }

    @Test
    fun limitChoicesCoverNoLimitAndTypicalSizes() {
        assertEquals(listOf(0, 5, 10, 50, 100), AutoDownloadConfig.LIMIT_CHOICES_MB)
        assertTrue(AutoDownloadConfig.LIMIT_CHOICES_MB.contains(AutoDownloadConfig.DEFAULT.limitMb))
    }
}
