package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.AppUpdater

/** Имя APK в релизе — контракт с .github/workflows/release.yml. */
class AppUpdaterNameTest {
    @Test
    fun parsesVersionNameAndCode() {
        val m = AppUpdater.APK_NAME.matchEntire("spiritus-1.2.0-3.apk")!!
        assertEquals("1.2.0", m.groupValues[1])
        assertEquals("3", m.groupValues[2])
    }

    @Test
    fun parsesPreReleaseSuffix() {
        val m = AppUpdater.APK_NAME.matchEntire("spiritus-2.0.0-rc1-15.apk")!!
        assertEquals("2.0.0-rc1", m.groupValues[1])
        assertEquals("15", m.groupValues[2])
    }

    @Test
    fun ignoresOtherAssets() {
        assertNull(AppUpdater.APK_NAME.matchEntire("app-debug.apk"))
        assertNull(AppUpdater.APK_NAME.matchEntire("spiritus-1.2.0-3.apk.sha256"))
    }
}
