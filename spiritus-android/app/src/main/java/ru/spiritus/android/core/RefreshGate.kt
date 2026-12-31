package ru.spiritus.android.core

/**
 * #498: решает, когда обновлять кэш (паки смайликов/стикеров) — чистая логика без Android.
 * После успеха — не чаще раза за [ttlMs]; после неудачи повтор не раньше чем через [retryMs];
 * параллельно — один запрос. Пока данные есть ([hasData]), показываем кэш, а обновляем фоном.
 */
class RefreshGate(private val ttlMs: Long, private val retryMs: Long = 30_000L) {
    private var lastOk = 0L
    private var lastAttempt = 0L
    private var inFlight = false

    @get:Synchronized val hasData: Boolean get() = lastOk > 0L

    /** true — вызывающий обязан начать обновление и затем вызвать [done]. */
    @Synchronized fun tryStart(now: Long): Boolean {
        if (inFlight) return false
        if (lastOk > 0L && now - lastOk <= ttlMs) return false
        if (lastAttempt > 0L && now - lastAttempt < retryMs) return false
        inFlight = true
        lastAttempt = now
        return true
    }

    @Synchronized fun done(now: Long, ok: Boolean) {
        inFlight = false
        if (ok) lastOk = now
    }

    /** Запрос отменён (закрыли экран) — не считать неудачей: повторить можно сразу. */
    @Synchronized fun cancelled() {
        inFlight = false
        lastAttempt = 0L
    }

    /** Правка паков: следующий вызов обновит кэш (старые данные до тех пор показываются). */
    @Synchronized fun invalidate() {
        lastOk = if (lastOk > 0L) 1L else 0L
        lastAttempt = 0L
    }
}

/** #498: порядок «Назад» в чате — одно место (сверху вниз — что закрывается первым). */
enum class BackStep { VIDEO, VOICE, SELECTION, PANEL, BOT_KEYBOARD, STICKER_PANEL, EMOJI_SUGGEST, EDITING, NONE }

object ChatBack {
    fun next(
        videoActive: Boolean, voiceActive: Boolean, selection: Boolean, panelOpen: Boolean,
        stickerPanel: Boolean, emojiSuggest: Boolean, editing: Boolean,
        botKeyboard: Boolean = false,
    ): BackStep = when {
        videoActive -> BackStep.VIDEO
        voiceActive -> BackStep.VOICE
        selection -> BackStep.SELECTION
        stickerPanel -> BackStep.STICKER_PANEL // подсказки закрываются раньше панели эмодзи/стикеров (#498)
        emojiSuggest -> BackStep.EMOJI_SUGGEST
        botKeyboard -> BackStep.BOT_KEYBOARD // #708: клавиатура бота закрывается как панель
        panelOpen -> BackStep.PANEL
        editing -> BackStep.EDITING
        else -> BackStep.NONE
    }
}
