package ru.spiritus.android.core.call

/** #468: решения об уведомлениях звонка (чистая логика). */
object CallNotifyLogic {
    /**
     * «Пропущенный звонок» — только когда входящий (мы получатель) закончился по MISSED.
     * ANSWERED_ELSEWHERE, DECLINED, CANCELLED (сбросил звонящий), FAILED пропущенными не считаем.
     */
    fun shouldNotifyMissed(prev: CallPhase, now: CallPhase, isCaller: Boolean, reason: CallEndReason?): Boolean =
        prev == CallPhase.INCOMING && now == CallPhase.ENDED && !isCaller && reason == CallEndReason.MISSED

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
}
