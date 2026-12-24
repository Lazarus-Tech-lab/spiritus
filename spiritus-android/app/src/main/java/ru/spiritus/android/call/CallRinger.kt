package ru.spiritus.android.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.call.RingPolicy
import ru.spiritus.android.core.call.RingerMode

/**
 * #468: рингтон и вибрация входящего звонка. Решение о том, что играть, — [RingPolicy];
 * [start] идемпотентен, [stop] — при любом выходе из фазы INCOMING.
 */
class CallRinger(context: Context) {
    private val ctx = context.applicationContext
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var ringing = false

    /** [ringtoneUri]: null — системный по умолчанию, "" — без звука. */
    fun start(ringtoneUri: String?, vibrate: Boolean) {
        if (ringing) return
        val audio = ctx.getSystemService(AudioManager::class.java)
        val mode = when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> RingerMode.SILENT
            AudioManager.RINGER_MODE_VIBRATE -> RingerMode.VIBRATE
            else -> RingerMode.NORMAL
        }
        val decision = RingPolicy.decide(mode, vibrate, ringtoneUri)
        if (!decision.sound && !decision.vibrate) return
        ringing = true
        if (decision.sound) runCatching {
            val uri = ringtoneUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val r = RingtoneManager.getRingtone(ctx, uri)
            if (r != null) {
                r.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
                r.play()
                ringtone = r
            }
        }.onFailure { AppLog.i("call", "ringtone: ${it.message}") }
        if (decision.vibrate) runCatching {
            val v = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (v != null && v.hasVibrator()) {
                // Пауза-вибрация-пауза, повтор с индекса 0.
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 1000), 0))
                vibrator = v
            }
        }.onFailure { AppLog.i("call", "vibrate: ${it.message}") }
    }

    fun stop() {
        if (!ringing) return
        ringing = false
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
    }
}
