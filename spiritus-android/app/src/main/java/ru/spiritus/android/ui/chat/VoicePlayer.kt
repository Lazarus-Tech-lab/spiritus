package ru.spiritus.android.ui.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.kit.Reactive

/**
 * Проигрыватель голосовых чата: один на экран — воспроизведение не обрывается, когда пузырь
 * уходит за край ленты. Аудиофокус берётся только на время реального звука (#75).
 */
class VoicePlayer(private val context: Context, private val vm: MainViewModel, private val scope: CoroutineScope) : Reactive() {
    /** Вложение, загруженное в плеер (играет или на паузе). */
    var currentId by state<String?>(null); private set
    var playing by state(false); private set
    var loadingId by state<String?>(null); private set
    var positionMs by state(0); private set
    var durationMs by state(0); private set
    var speed by state(1f); private set
    /** Голосовое дослушано до конца — экран решает, играть ли следующее. */
    var onFinished: (String) -> Unit = {}

    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var loadJob: Job? = null
    private val focus = MediaAudioFocus(context, AudioAttributes.CONTENT_TYPE_SPEECH) { pause() }

    fun toggle(att: AttachmentResponse, key: ByteArray?) {
        when {
            currentId == att.id && playing -> pause()
            currentId == att.id && player != null -> resume()
            else -> play(att, key)
        }
    }

    fun play(att: AttachmentResponse, key: ByteArray?) {
        stop()
        loadingId = att.id
        loadJob = scope.launch {
            var fresh: MediaPlayer? = null
            try {
                val file = downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.audio", key)
                val p = MediaPlayer()
                fresh = p
                withContext(Dispatchers.IO) {
                    p.setAudioAttributes(focus.audioAttributes())
                    p.setDataSource(file.absolutePath)
                    p.prepare()
                }
                p.setOnCompletionListener { finished(att.id) }
                player = p
                currentId = att.id
                durationMs = p.duration
                positionMs = 0
                resume()
                VoicePlayedStore.mark(context, att.id)
            } catch (e: CancellationException) {
                fresh?.release()
                throw e
            } catch (e: Exception) {
                fresh?.release()
                focus.abandon()
            } finally {
                if (loadingId == att.id) loadingId = null
            }
        }
    }

    private fun resume() {
        val p = player ?: return
        if (!focus.request()) return
        applySpeed(p)
        p.start()
        playing = true
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive && playing) {
                positionMs = runCatching { p.currentPosition }.getOrDefault(positionMs)
                delay(100)
            }
        }
    }

    private fun applySpeed(p: MediaPlayer) { runCatching { p.playbackParams = PlaybackParams().setSpeed(speed) } }

    fun pause() {
        runCatching { player?.takeIf { it.isPlaying }?.pause() }
        ticker?.cancel()
        focus.abandon()
        playing = false
    }

    private fun finished(id: String) {
        stop()
        onFinished(id)
    }

    /** Остановить и выгрузить (начало записи, уход с экрана). */
    fun stop() {
        loadJob?.cancel(); loadJob = null
        ticker?.cancel()
        focus.abandon()
        runCatching { player?.release() }
        player = null
        currentId = null
        loadingId = null
        playing = false
        positionMs = 0
    }

    /** Перемотка: [fraction] 0..1. */
    fun seek(id: String, fraction: Float) {
        if (currentId != id || durationMs <= 0) return
        val ms = (fraction * durationMs).toInt()
        runCatching { player?.seekTo(ms) }
        positionMs = ms
    }

    fun cycleSpeed() {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        // Смена скорости на паузе сама запускает MediaPlayer — применим при старте.
        player?.takeIf { playing }?.let { applySpeed(it) }
    }
}

/** Какие голосовые уже прослушаны — для точки «новое». */
internal object VoicePlayedStore {
    private fun prefs(context: Context) = context.getSharedPreferences("voice_played", Context.MODE_PRIVATE)

    fun isPlayed(context: Context, id: String): Boolean = prefs(context).getStringSet("ids", emptySet())?.contains(id) == true

    fun mark(context: Context, id: String) {
        val p = prefs(context)
        val set = (p.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet()
        if (set.add(id)) p.edit().putStringSet("ids", set).apply()
    }
}
