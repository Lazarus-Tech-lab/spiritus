package ru.spiritus.android.core.call

/** #473: что системное соединение (Telecom) делает в ответ на смену фазы звонка. */
sealed interface TelecomAction {
    data object None : TelecomAction
    data object Ringing : TelecomAction
    data object Dialing : TelecomAction
    data object Active : TelecomAction
    data class Disconnect(val cause: TelecomCause) : TelecomAction
}

/** Причина завершения без зависимости от android.telecom (в коде переводится в DisconnectCause). */
enum class TelecomCause { LOCAL, REMOTE, REJECTED, MISSED, BUSY, CANCELED, ERROR, ANSWERED_ELSEWHERE, OTHER }

/** Чистая логика self-managed Telecom: когда он нужен и как состояния Connection идут за [CallPhase]. */
object TelecomPolicy {
    const val MIN_SDK = 26
    /** Сколько ждём onCreate*Connection от системы, прежде чем уйти на текущий путь. */
    const val CONNECTION_TIMEOUT_MS = 3_000L

    /** Использовать Telecom: выключатель включён, SDK подходит и для этого звонка не было сбоя. */
    fun shouldUse(enabled: Boolean, sdk: Int, failedForCall: Boolean): Boolean =
        enabled && sdk >= MIN_SDK && !failedForCall

    /** [local] — звонок завершили мы (сброс из UI/уведомления/системы); различимо только для COMPLETED. */
    fun causeOf(reason: CallEndReason?, local: Boolean = false): TelecomCause = when (reason) {
        CallEndReason.COMPLETED -> if (local) TelecomCause.LOCAL else TelecomCause.REMOTE
        CallEndReason.DECLINED -> TelecomCause.REJECTED
        CallEndReason.CANCELLED -> TelecomCause.CANCELED
        CallEndReason.MISSED -> TelecomCause.MISSED
        CallEndReason.BUSY -> TelecomCause.BUSY
        CallEndReason.FAILED -> TelecomCause.ERROR
        CallEndReason.ANSWERED_ELSEWHERE -> TelecomCause.ANSWERED_ELSEWHERE
        CallEndReason.UNKNOWN, null -> TelecomCause.OTHER
    }

    /** Действие для смены фазы [prev] -> [phase]; при той же фазе (дедуп) и в нейтральных фазах — [TelecomAction.None]. */
    fun action(prev: CallPhase, phase: CallPhase, reason: CallEndReason?, local: Boolean = false): TelecomAction {
        if (prev == phase) return TelecomAction.None
        return when (phase) {
            CallPhase.INCOMING -> TelecomAction.Ringing
            CallPhase.OUTGOING -> TelecomAction.Dialing
            CallPhase.ACTIVE, CallPhase.RECONNECTING ->
                // RECONNECTING после ACTIVE уже активен: повтор не нужен.
                if (prev == CallPhase.ACTIVE || prev == CallPhase.RECONNECTING) TelecomAction.None else TelecomAction.Active
            CallPhase.ENDED -> TelecomAction.Disconnect(causeOf(reason, local))
            CallPhase.IDLE, CallPhase.CONNECTING -> TelecomAction.None
        }
    }

    /** Началcя новый звонок: вошли в INCOMING/OUTGOING не из них же (ENDED -> INCOMING без IDLE тоже новый). */
    fun isNewCall(prev: CallPhase, phase: CallPhase): Boolean =
        (phase == CallPhase.INCOMING || phase == CallPhase.OUTGOING) && prev != CallPhase.INCOMING && prev != CallPhase.OUTGOING

    /** Системный «ответить» нужно передать в accept только для входящего, ещё не принятого. */
    fun shouldAccept(phase: CallPhase): Boolean = phase == CallPhase.INCOMING

    /** Системный «сбросить/завершить» нужно передать в hangup только пока звонок жив (повторный вызов — no-op). */
    fun shouldHangup(phase: CallPhase): Boolean = when (phase) {
        CallPhase.IDLE, CallPhase.ENDED -> false
        else -> true
    }
}
