package ru.spiritus.android.nowplaying

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.spiritus.android.SpiritusApp

/** #334: доступ к уведомлениям нужен только чтобы читать активные медиасессии; уведомления мы не трогаем. */
fun hasNowPlayingAccess(context: Context): Boolean {
    val cn = ComponentName(context, NowPlayingListenerService::class.java).flattenToString()
    return Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        ?.split(":")?.contains(cn) == true
}

/**
 * #334: «Сейчас слушаю». Следит за MediaSession других приложений ([MediaSessionManager.getActiveSessions]),
 * отдаёт состояние в [NowPlayingTracker] и шлёт PUT/DELETE на сервер. Работает только при включённом флаге.
 */
class NowPlayingListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val tracker = NowPlayingTracker()
    private var enabled = false
    private var controllers: List<MediaController> = emptyList()
    private var connected = false
    private var flagJob: Job? = null

    /** Не привязан к [scope]: переживает onDestroy, чтобы DELETE статуса дошёл. */
    private val fireAndForget = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate()
        override fun onMetadataChanged(metadata: MediaMetadata?) = evaluate()
        override fun onSessionDestroyed() = refreshSessions()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { refreshSessions() }

    private val ticker = object : Runnable {
        override fun run() {
            evaluate()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onListenerConnected() {
        connected = true
        val app = application as SpiritusApp
        flagJob?.cancel()
        flagJob = scope.launch {
            app.container.nowPlayingFlag().collect { on ->
                // #573: доступ к уведомлениям отозван, а флаг остался — сбрасываем (переключатель = поведение).
                if (on && !hasNowPlayingAccess(this@NowPlayingListenerService)) {
                    app.container.setNowPlayingFlag(false)
                    return@collect
                }
                enabled = on
                if (on && connected) start() else stop()
            }
        }
    }

    override fun onListenerDisconnected() {
        connected = false
        flagJob?.cancel()
        flagJob = null
        stop()
        // #573: отключение слушателя из-за отзыва доступа — флаг сбрасываем.
        if (!hasNowPlayingAccess(this)) {
            val c = (application as SpiritusApp).container
            fireAndForget.launch { runCatching { c.setNowPlayingFlag(false) } }
        }
    }

    override fun onDestroy() {
        flagJob?.cancel()
        stop()
        // DELETE из stop() не должен оборваться отменой scope: шлём в отдельном, живущем до ответа.
        scope.cancel()
        super.onDestroy()
    }

    // Уведомления не читаем и не меняем.
    override fun onNotificationPosted(sbn: StatusBarNotification?) = Unit
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    private fun manager() = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager

    private fun start() {
        val cn = ComponentName(this, NowPlayingListenerService::class.java)
        runCatching { manager().addOnActiveSessionsChangedListener(sessionsListener, cn) }
        refreshSessions()
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, TICK_MS)
    }

    private fun stop() {
        handler.removeCallbacks(ticker)
        runCatching { manager().removeOnActiveSessionsChangedListener(sessionsListener) }
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = emptyList()
        apply(tracker.disable())
    }

    private fun refreshSessions() {
        if (!enabled || !connected) return
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        val cn = ComponentName(this, NowPlayingListenerService::class.java)
        controllers = runCatching { manager().getActiveSessions(cn) }.getOrDefault(emptyList())
            .filter { it.packageName != packageName }
        controllers.forEach { runCatching { it.registerCallback(callback, handler) } }
        evaluate()
    }

    private fun evaluate() {
        if (!enabled) return
        val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val md = playing?.metadata
        val track = md?.let {
            val title = it.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = (it.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
            NowTrack(artist, title)
        }
        apply(tracker.onState(track, playing != null, System.currentTimeMillis()))
    }

    private fun apply(action: NowPlayingAction) {
        val api = (application as SpiritusApp).container.api
        when (action) {
            NowPlayingAction.None -> Unit
            is NowPlayingAction.Send -> scope.launch { runCatching { api.setNowPlaying(action.track.artist, action.track.title) } }
            NowPlayingAction.Clear -> fireAndForget.launch { runCatching { api.clearNowPlaying() } }
        }
    }

    private companion object {
        const val TICK_MS = 10_000L
    }
}
