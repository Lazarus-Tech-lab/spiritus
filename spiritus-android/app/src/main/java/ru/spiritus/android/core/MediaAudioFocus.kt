package ru.spiritus.android.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * #75: аудиофокус запрашивается только в момент реального воспроизведения
 * (старт голосового/видео/предпросмотра записи) и сразу освобождается,
 * когда воспроизведение останавливается. На старте приложения фокус не
 * запрашивается нигде и никогда.
 */
class MediaAudioFocus(
    context: Context,
    private val contentType: Int, // AudioAttributes.CONTENT_TYPE_SPEECH или CONTENT_TYPE_MOVIE
    private val onLoss: () -> Unit,
) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null

    private val listener = AudioManager.OnAudioFocusChangeListener { hint ->
        // Любое отличие от «фокус regained» (LOSS / LOSS_TRANSIENT / CAN_DUCK) — ставим воспроизведение на паузу.
        if (hint != AudioManager.AUDIOFOCUS_GAIN) onLoss()
    }

    fun audioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(contentType)
        .build()

    /** Вызывать ПЕРЕД start(); false — не начинать воспроизведение. */
    fun request(): Boolean {
        abandon()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(audioAttributes())
            .setOnAudioFocusChangeListener(listener)
            .build()
        focusRequest = req
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    /** Вызывать при паузе/окончании/сокрытии воспроизведения. */
    fun abandon() {
        focusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
        focusRequest = null
    }
}