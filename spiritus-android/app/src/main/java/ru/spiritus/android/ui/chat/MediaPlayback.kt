package ru.spiritus.android.ui.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.VoicePlayedStore
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.kit.Reactive

/**
 * Плеер голосовых (#253): один на приложение, как в Telegram — новое голосовое останавливает
 * предыдущее, по окончании играет следующее непрослушанное из ленты ([onFinished]).
 * Строки ленты только показывают его состояние, поэтому переиспользование строк RecyclerView
 * воспроизведение не прерывает.
 */
object VoicePlayer : Reactive() {
    var currentId by state<String?>(null); private set
    var playing by state(false); private set
    var loading by state(false); private set
    var positionMs by state(0); private set
    var durationMs by state(0); private set
    var speed by state(1f); private set

    /** Вызывается по окончании голосового: экран чата решает, что играть дальше (#42). */
    var onFinished: ((String) -> Unit)? = null

    private var player: MediaPlayer? = null
    private var focus: MediaAudioFocus? = null
    private var ticker: Job? = null
    private val scope: CoroutineScope = MainScope()

    fun toggle(context: Context, vm: MainViewModel, att: AttachmentResponse, secretKey: ByteArray?) {
        if (currentId == att.id && player != null) {
            if (playing) pause() else resume()
            return
        }
        play(context, vm, att, secretKey)
    }

    fun play(context: Context, vm: MainViewModel, att: AttachmentResponse, secretKey: ByteArray?) {
        stop()
        currentId = att.id
        positionMs = 0
        durationMs = (att.durationSec ?: 0) * 1000
        val f = MediaAudioFocus(context.applicationContext, AudioAttributes.CONTENT_TYPE_SPEECH) { pause() }
        focus = f
        // #75: аудиофокус — только в момент реального воспроизведения.
        if (!f.request()) { currentId = null; return }
        loading = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.audio", secretKey) }
                val p = withContext(Dispatchers.IO) {
                    MediaPlayer().apply {
                        setAudioAttributes(f.audioAttributes())
                        setDataSource(file.absolutePath)
                        prepare()
                    }
                }
                if (currentId != att.id) { p.release(); return@launch }
                player = p
                durationMs = p.duration
                p.setOnCompletionListener {
                    val id = currentId
                    stop()
                    if (id != null) onFinished?.invoke(id)
                }
                applySpeed()
                p.start()
                playing = true
                VoicePlayedStore.markListened(context, vm, att.id, att.listenedByMe == true) // #351
                startTicker()
            } catch (e: Exception) {
                stop()
            } finally {
                loading = false
            }
        }
    }

    fun pause() {
        runCatching { player?.pause() }
        focus?.abandon()
        playing = false
    }

    private fun resume() {
        val p = player ?: return
        if (focus?.request() == false) return
        applySpeed()
        p.start()
        playing = true
        startTicker()
    }

    /** #42: новая запись голосового гасит все плееры. */
    fun stop() {
        ticker?.cancel()
        runCatching { player?.release() }
        player = null
        focus?.abandon()
        focus = null
        playing = false
        loading = false
        currentId = null
        positionMs = 0
    }

    fun seekTo(ms: Int) {
        val p = player ?: return
        if (durationMs <= 0) return
        val target = ms.coerceIn(0, durationMs)
        runCatching { p.seekTo(target) }
        positionMs = target
    }

    fun cycleSpeed() {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        applySpeed()
    }

    private fun applySpeed() {
        runCatching { player?.playbackParams = PlaybackParams().setSpeed(speed) }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (playing) {
                runCatching { player?.let { positionMs = it.currentPosition; if (!it.isPlaying) playing = false } }
                delay(200)
            }
        }
    }
}
