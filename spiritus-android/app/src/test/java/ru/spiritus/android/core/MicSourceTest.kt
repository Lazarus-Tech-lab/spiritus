package ru.spiritus.android.core

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #350: настройка микрофона для голосовых. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MicSourceTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun defaultsToAutoAndPersists() {
        assertEquals(MicSource.AUTO, MicSource.get(ctx))
        MicSource.set(ctx, MicSource.HEADSET)
        assertEquals(MicSource.HEADSET, MicSource.get(ctx))
        MicSource.set(ctx, MicSource.PHONE)
        assertEquals(MicSource.PHONE, MicSource.get(ctx))
    }

    @Test fun unknownValueFallsBackToAuto() {
        ctx.getSharedPreferences("voice_settings", Context.MODE_PRIVATE).edit().putString("mic", "usb-cable").commit()
        assertEquals(MicSource.AUTO, MicSource.get(ctx))
    }

    @Test fun noHeadsetByDefault() = assertFalse(MicSource.headsetConnected(ctx))
}
