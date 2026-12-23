package ru.spiritus.android.ui.chat

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.spiritus.android.data.SseHub

/** #326: прочтение отмечается, только если пользователь видит чат. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReadGateTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val power get() = shadowOf(ctx.getSystemService(Context.POWER_SERVICE) as PowerManager)
    private val keyguard get() = shadowOf(ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager)

    @Before fun setUp() {
        SseHub.appInForeground = true
        power.setIsInteractive(true)
        keyguard.setKeyguardLocked(false)
    }

    @After fun tearDown() { SseHub.appInForeground = false }

    @Test fun openChatOnUnlockedScreenReads() = assertTrue(ReadGate.canRead(ctx, visible = true))

    @Test fun hiddenChatDoesNotRead() = assertFalse(ReadGate.canRead(ctx, visible = false))

    @Test fun backgroundDoesNotRead() {
        SseHub.appInForeground = false
        assertFalse(ReadGate.canRead(ctx, visible = true))
    }

    @Test fun screenOffDoesNotRead() {
        power.setIsInteractive(false)
        assertFalse(ReadGate.canRead(ctx, visible = true))
    }

    @Test fun lockedScreenDoesNotRead() {
        keyguard.setKeyguardLocked(true)
        assertFalse(ReadGate.canRead(ctx, visible = true))
    }
}
