package ru.spiritus.android.core.call

/**
 * #598: «исходящий видео-звонок ждёт включения камеры». Привязан к id конкретного звонка,
 * чтобы неудачный старт не включил камеру на следующем (входящем) звонке.
 */
class PendingVideoCall {
    private var armed = false
    private var callId: String? = null
    private var timerStarted = false

    enum class Action { NONE, START_TIMER, CANCEL_TIMER }

    val isArmed: Boolean get() = armed

    fun arm() { armed = true; callId = null; timerStarted = false }
    fun bind(id: String) { if (armed) callId = id }
    fun clear() { armed = false; callId = null; timerStarted = false }

    /** true один раз — если звонок [currentCallId] тот самый, что был запущен с видео. */
    fun take(currentCallId: String?): Boolean {
        if (!armed || callId == null || callId != currentCallId) return false
        clear()
        return true
    }

    /**
     * Решение после каждого перехода машины. Сброс — только на терминальном состоянии этого звонка
     * (или неудачном старте без id), на другом звонке (в т.ч. входящем); IDLE/Snapshot во время старта флаг не трогают.
     * Таймер «камера недоступна» стартует, когда собеседник ответил (CONNECTING и дальше), а не во время гудков.
     */
    fun onTransition(phase: CallPhase, currentCallId: String?): Action {
        if (!armed) return Action.NONE
        val bound = callId
        if (bound == null) {
            return when {
                phase == CallPhase.ENDED || phase == CallPhase.INCOMING -> { clear(); Action.CANCEL_TIMER }
                else -> Action.NONE
            }
        }
        if (currentCallId != null && currentCallId != bound) { clear(); return Action.CANCEL_TIMER }
        if (currentCallId == bound) {
            when (phase) {
                CallPhase.ENDED -> { clear(); return Action.CANCEL_TIMER }
                CallPhase.CONNECTING, CallPhase.ACTIVE, CallPhase.RECONNECTING ->
                    if (!timerStarted) { timerStarted = true; return Action.START_TIMER }
                else -> {}
            }
        }
        return Action.NONE
    }
}
