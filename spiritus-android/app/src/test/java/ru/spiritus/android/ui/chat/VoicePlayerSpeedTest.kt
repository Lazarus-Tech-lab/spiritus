package ru.spiritus.android.ui.chat

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #330: скорость голосовых запоминается между запусками; остановка сбрасывает подпись мини-плеера. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoicePlayerSpeedTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @After fun reset() {
        ctx.getSharedPreferences("voice_player", Context.MODE_PRIVATE).edit().clear().commit()
        VoicePlayer.init(ctx)
    }

    @Test fun speedPersists() {
        VoicePlayer.init(ctx)
        assertEquals(1f, VoicePlayer.speed)
        VoicePlayer.cycleSpeed()
        assertEquals(1.5f, VoicePlayer.speed)
        VoicePlayer.cycleSpeed()
        assertEquals(2f, VoicePlayer.speed)
        // «перезапуск»: значение читается из настроек
        VoicePlayer.init(ctx)
        assertEquals(2f, VoicePlayer.speed)
    }

    @Test fun stopClearsNowPlaying() {
        VoicePlayer.stop()
        assertNull(VoicePlayer.currentId)
        assertNull(VoicePlayer.chatId)
        assertNull(VoicePlayer.title)
    }
}
