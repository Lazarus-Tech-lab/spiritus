package ru.spiritus.android.core.call

/**
 * #598: «исходящий видео-звонок ждёт включения камеры». Привязан к id конкретного звонка,
 * чтобы неудачный старт не включил камеру на следующем (входящем) звонке.
 */
class PendingVideoCall {
    private var armed = false
    private var callId: String? = null

    val isArmed: Boolean get() = armed

    fun arm() { armed = true; callId = null }
    fun bind(id: String) { if (armed) callId = id }
    fun clear() { armed = false; callId = null }

    /** true один раз — если звонок [currentCallId] тот самый, что был запущен с видео. */
    fun take(currentCallId: String?): Boolean {
        if (!armed || callId == null || callId != currentCallId) return false
        clear()
        return true
    }
}
