package ru.spiritus.android.core.call

/** #533: отложенное «Ответить» для конкретного звонка. */
data class PendingAnswer(val callId: String, val untilMs: Long)

/** #468: решения об уведомлениях звонка (чистая логика). */
object CallNotifyLogic {
    /**
     * «Пропущенный звонок» — когда входящий (мы получатель) закончился по MISSED или CANCELLED
     * (звонящий сбросил до ответа, #522 — как в Telegram). Наш собственный сброс даёт DECLINED, не CANCELLED.
     * ANSWERED_ELSEWHERE, DECLINED, FAILED пропущенными не считаем.
     */
    fun shouldNotifyMissed(prev: CallPhase, now: CallPhase, isCaller: Boolean, reason: CallEndReason?): Boolean =
        prev == CallPhase.INCOMING && now == CallPhase.ENDED && !isCaller && (reason == CallEndReason.MISSED || reason == CallEndReason.CANCELLED)

    /** Входящее уведомление нужно, пока звонок в фазе INCOMING. */
    fun showIncoming(phase: CallPhase): Boolean = phase == CallPhase.INCOMING

    /** Уведомление входящего нужно, пока INCOMING и приложение не на переднем плане (иначе звонок виден в самом приложении). */
    fun shouldShowIncomingNotification(phase: CallPhase, appInForeground: Boolean): Boolean =
        showIncoming(phase) && !appInForeground

    /**
     * Держать Activity поверх блокировки: звонок live и открыт экран звонка. Исключение — входящий,
     * пока экран ещё не открывался (Activity запущена full-screen intent и сама откроет экран);
     * после закрытия экрана ([screenClosedInCall]) флаги снимаем, чтобы чаты не светились поверх блокировки.
     */
    fun keepOverLockscreen(phase: CallPhase, screenOpen: Boolean, screenClosedInCall: Boolean): Boolean {
        val live = phase != CallPhase.IDLE && phase != CallPhase.ENDED
        return live && (screenOpen || (phase == CallPhase.INCOMING && !screenClosedInCall))
    }

    /** Бабл звонка в чате приходит как сообщение — обычное уведомление о сообщении не показываем. */
    fun skipMessageNotification(isCallBubble: Boolean): Boolean = isCallBubble

    /**
     * #533: «Ответить» применяем только к INCOMING с тем же [callId] и до дедлайна — иначе после
     * отменённого A кнопка приняла бы следующий звонок B.
     */
    fun shouldApplyPendingAnswer(phase: CallPhase, callId: String?, pending: PendingAnswer?, nowMs: Long): Boolean =
        pending != null && phase == CallPhase.INCOMING && callId != null && callId == pending.callId && pending.untilMs > nowMs

    /** #533: сбросить намерение при ENDED его звонка (любая причина). */
    fun clearPendingOnPhase(pending: PendingAnswer?, phase: CallPhase, callId: String?): PendingAnswer? =
        if (pending != null && phase == CallPhase.ENDED && callId == pending.callId) null else pending

    /** #522: держать SSE без демона, пока звонок жив (иначе сигналинг оборвётся через 30 с в фоне). */
    fun holdSseForCall(phase: CallPhase): Boolean = phase != CallPhase.IDLE && phase != CallPhase.ENDED
}
