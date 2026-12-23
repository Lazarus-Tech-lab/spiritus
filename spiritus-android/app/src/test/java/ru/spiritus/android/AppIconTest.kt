package ru.spiritus.android

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.spiritus.android.core.AppIcon
import ru.spiritus.android.core.AppIconVariant

/** #395: переключение иконки — включён ровно один алиас лаунчера. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppIconTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun state(v: AppIconVariant) = ctx.packageManager.getComponentEnabledSetting(v.component(ctx))

    @Test
    fun defaultIsStandard() {
        assertEquals(AppIconVariant.STANDARD, AppIcon.current(ctx))
    }

    @Test
    fun switchesBothWays() {
        AppIcon.set(ctx, AppIconVariant.MINIMAL)
        assertEquals(AppIconVariant.MINIMAL, AppIcon.current(ctx))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state(AppIconVariant.MINIMAL))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(AppIconVariant.STANDARD))

        AppIcon.set(ctx, AppIconVariant.STANDARD)
        assertEquals(AppIconVariant.STANDARD, AppIcon.current(ctx))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state(AppIconVariant.STANDARD))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(AppIconVariant.MINIMAL))
    }
}
