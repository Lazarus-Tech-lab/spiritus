package ru.spiritus.android.nowplaying

/** #334: трек, который сейчас играет в другом приложении. */
data class NowTrack(val artist: String, val title: String)

sealed interface NowPlayingAction {
    data object None : NowPlayingAction
    data class Send(val track: NowTrack) : NowPlayingAction
    data object Clear : NowPlayingAction
}

/**
 * #334: чистая логика (без Android API): когда слать статус «слушаю» на сервер.
 * Смена трека — сразу; тот же трек — продление раз в [RENEW_MS] (TTL на сервере 60 с);
 * пауза/стоп — [NowPlayingAction.Clear] только через [PAUSE_GRACE_MS], чтобы не мигать между треками.
 */
class NowPlayingTracker {
    private var sent: NowTrack? = null
    private var sentAt = 0L
    private var idleSince: Long? = null

    /** Вызывать при любом событии медиасессии и по таймеру. [track] == null или [playing] == false — не играет. */
    fun onState(track: NowTrack?, playing: Boolean, now: Long): NowPlayingAction {
        val valid = track?.takeIf { playing && it.title.isNotBlank() }
        if (valid != null) {
            idleSince = null
            if (valid != sent || now - sentAt >= RENEW_MS) {
                sent = valid; sentAt = now
                return NowPlayingAction.Send(valid)
            }
            return NowPlayingAction.None
        }
        if (sent == null) return NowPlayingAction.None
        val since = idleSince ?: now.also { idleSince = it }
        if (now - since >= PAUSE_GRACE_MS) {
            reset()
            return NowPlayingAction.Clear
        }
        return NowPlayingAction.None
    }

    /** Переключатель выключен / сервис отключён: снять статус сразу (если он был отправлен). */
    fun disable(): NowPlayingAction {
        val had = sent != null
        reset()
        return if (had) NowPlayingAction.Clear else NowPlayingAction.None
    }

    private fun reset() { sent = null; sentAt = 0L; idleSince = null }

    companion object {
        const val RENEW_MS = 30_000L
        const val PAUSE_GRACE_MS = 30_000L
    }
}
