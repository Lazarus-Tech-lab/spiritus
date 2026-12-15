package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.ThemePrefs

/** #5: старые id тем читаются как палитра + режим, расписание работает через полночь. */
class ThemeModeTest {
    @Test
    fun legacyIdsSplitIntoPaletteAndMode() {
        assertEquals(ThemeIds.MATERIAL to ThemeMode.DARK, ThemePrefs.split("material_dark"))
        assertEquals(ThemeIds.MATERIAL to ThemeMode.LIGHT, ThemePrefs.split("material_light"))
        assertEquals("vim:gruvbox" to ThemeMode.DARK, ThemePrefs.split("vim:gruvbox:dark"))
        assertEquals("vim:nord" to ThemeMode.LIGHT, ThemePrefs.split("vim:nord:light"))
    }

    @Test
    fun newIdsCarryNoMode() {
        assertEquals(ThemeIds.DYNAMIC to null, ThemePrefs.split("dynamic"))
        assertEquals("vim:gruvbox" to null, ThemePrefs.split("vim:gruvbox"))
        assertEquals(ThemeIds.MATERIAL to null, ThemePrefs.split("material"))
        assertEquals(ThemeIds.DYNAMIC to null, ThemePrefs.split(""))
    }

    @Test
    fun nightAcrossMidnight() {
        val from = 22 * 60; val to = 7 * 60
        assertTrue(ThemePrefs.isNight(23 * 60, from, to))
        assertTrue(ThemePrefs.isNight(0, from, to))
        assertTrue(ThemePrefs.isNight(6 * 60 + 59, from, to))
        assertFalse(ThemePrefs.isNight(7 * 60, from, to))
        assertFalse(ThemePrefs.isNight(12 * 60, from, to))
        assertTrue(ThemePrefs.isNight(from, from, to))
    }

    @Test
    fun nightWithinDayAndEmpty() {
        assertTrue(ThemePrefs.isNight(14 * 60, 13 * 60, 15 * 60))
        assertFalse(ThemePrefs.isNight(15 * 60, 13 * 60, 15 * 60))
        assertFalse(ThemePrefs.isNight(600, 600, 600))
    }

    @Test
    fun modeResolution() {
        assertTrue(ThemePrefs.isDark(ThemeMode.SYSTEM, true, 720, 0, 0))
        assertFalse(ThemePrefs.isDark(ThemeMode.SYSTEM, false, 720, 0, 0))
        assertTrue(ThemePrefs.isDark(ThemeMode.DARK, false, 720, 0, 0))
        assertFalse(ThemePrefs.isDark(ThemeMode.LIGHT, true, 720, 0, 0))
        assertTrue(ThemePrefs.isDark(ThemeMode.SCHEDULE, false, 23 * 60, 22 * 60, 7 * 60))
        assertEquals("07:05", ThemePrefs.formatMinutes(425))
    }
}
