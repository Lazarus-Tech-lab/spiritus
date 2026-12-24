package ru.spiritus.android.core.call

/** #467: фазы звонка 1:1. */
enum class CallPhase { IDLE, OUTGOING, INCOMING, CONNECTING, ACTIVE, RECONNECTING, ENDED }

/** Почему звонок закончился (для экрана и бабла); ANSWERED_ELSEWHERE — принят на другом устройстве. */
enum class CallEndReason { COMPLETED, DECLINED, CANCELLED, MISSED, BUSY, FAILED, ANSWERED_ELSEWHERE, UNKNOWN }

/** Соответствие строки сервера (`reason`) причине; null/пусто — [CallEndReason.COMPLETED] не подставляем, это UNKNOWN. */
fun endReasonOf(raw: String?): CallEndReason = when (raw?.uppercase()) {
    "COMPLETED" -> CallEndReason.COMPLETED
    "DECLINED" -> CallEndReason.DECLINED
    "CANCELLED" -> CallEndReason.CANCELLED
    "MISSED" -> CallEndReason.MISSED
    "BUSY" -> CallEndReason.BUSY
    "FAILED" -> CallEndReason.FAILED
    else -> CallEndReason.UNKNOWN
}

/**
 * Состояние звонка. Время — только параметром событий (машина чистая, без часов).
 * [deadlineMs] — крайний срок для CONNECTING/RECONNECTING; по его истечении звонок завершается FAILED.
 */
data class CallState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String? = null,
    val isCaller: Boolean = false,
    val endReason: CallEndReason? = null,
    val deadlineMs: Long? = null,
    val activeSinceMs: Long? = null,
    val lastRestartMs: Long = 0L,
) {
    /** Звонок занимает линию (экран/сервис/полоска нужны). */
    val isLive: Boolean get() = phase != CallPhase.IDLE && phase != CallPhase.ENDED
}

/** События, которые получает машина. */
sealed interface CallInput {
    /** Ответ сервера на POST /api/calls: [serverState] RINGING|ACTIVE|ENDED, [reason] — у сразу завершённого (BUSY). */
    data class StartOutgoing(val callId: String, val serverState: String, val reason: String?, val now: Long = 0L) : CallInput
    data class Incoming(val callId: String, val now: Long = 0L) : CallInput
    /** `call.accepted`: у звонящего — начинаем соединение, у получателя это принятие на другом устройстве. */
    data class Accepted(val now: Long) : CallInput
    data class LocalAccept(val now: Long) : CallInput
    /** POST accept не прошёл: [elsewhere] — 409 `err_call_answered_elsewhere`/`err_call_state`. */
    data class AcceptFailed(val elsewhere: Boolean) : CallInput
    data object LocalHangup : CallInput
    data class RemoteEnded(val reason: String?) : CallInput
    data class IceConnected(val now: Long) : CallInput
    /** ICE disconnected ([failed] = false) или failed ([failed] = true). */
    data class IceLost(val now: Long, val failed: Boolean) : CallInput
    data class Tick(val now: Long) : CallInput
    /** Сверка с сервером (GET /active при старте и переподключении SSE): [exists] — есть ли у меня живой звонок. */
    data class Snapshot(val exists: Boolean) : CallInput
    /** Экран закрыт — вернуться в IDLE. */
    data object Reset : CallInput
}

/** Побочные действия, которые выполняет рантайм ([ru.spiritus.android.call.CallManager]). */
sealed interface CallEffect {
    data object SendAccept : CallEffect
    data object SendDecline : CallEffect
    data class SendHangup(val failed: Boolean) : CallEffect
    data object CreateAndSendOffer : CallEffect
    /** Только у звонящего: повторный offer с iceRestart (бэк принимает offer лишь от него). */
    data object IceRestart : CallEffect
    data object StartTicker : CallEffect
    data object StopTicker : CallEffect
    /** Закрыть PeerConnection, аудио и сервис. */
    data object CloseSession : CallEffect
}

data class CallStep(val state: CallState, val effects: List<CallEffect> = emptyList())

object CallStateMachine {
    /** Сколько ждём соединение/переподключение, прежде чем завершить звонок с FAILED. */
    const val RECONNECT_TIMEOUT_MS = 25_000L
    /** Как часто звонящий повторяет offer с iceRestart, пока связи нет. */
    /** Сколько звонящий ждёт ответа, прежде чем отменить звонок сам (страховка от потерянного call.ended). */
    const val OUTGOING_TIMEOUT_MS = 60_000L
    /** #468: локальный дедлайн входящего (страховка от потерянного `call.ended(MISSED)`; сервер сбрасывает на 45 с). */
    const val INCOMING_TIMEOUT_MS = 60_000L
    const val RESTART_INTERVAL_MS = 8_000L

    fun reduce(s: CallState, input: CallInput): CallStep = when (input) {
        is CallInput.StartOutgoing -> when {
            s.phase != CallPhase.IDLE && s.phase != CallPhase.ENDED -> CallStep(s)
            input.serverState.equals("ENDED", ignoreCase = true) ->
                CallStep(CallState(CallPhase.ENDED, input.callId, true, endReasonOf(input.reason)))
            else -> CallStep(
                CallState(CallPhase.OUTGOING, input.callId, true, deadlineMs = input.now + OUTGOING_TIMEOUT_MS),
                listOf(CallEffect.StartTicker),
            )
        }
        is CallInput.Incoming ->
            if (s.phase == CallPhase.IDLE || s.phase == CallPhase.ENDED) CallStep(
                CallState(CallPhase.INCOMING, input.callId, false, deadlineMs = input.now + INCOMING_TIMEOUT_MS),
                listOf(CallEffect.StartTicker),
            ) else CallStep(s)
        is CallInput.Accepted -> when {
            s.phase == CallPhase.OUTGOING && s.isCaller -> CallStep(
                s.copy(phase = CallPhase.CONNECTING, deadlineMs = input.now + RECONNECT_TIMEOUT_MS),
                listOf(CallEffect.CreateAndSendOffer, CallEffect.StartTicker),
            )
            s.phase == CallPhase.INCOMING -> ended(s, CallEndReason.ANSWERED_ELSEWHERE, emptyList())
            else -> CallStep(s)
        }
        is CallInput.LocalAccept ->
            if (s.phase == CallPhase.INCOMING) CallStep(
                s.copy(phase = CallPhase.CONNECTING, deadlineMs = input.now + RECONNECT_TIMEOUT_MS),
                listOf(CallEffect.SendAccept, CallEffect.StartTicker),
            ) else CallStep(s)
        is CallInput.AcceptFailed ->
            if (s.phase == CallPhase.CONNECTING && !s.isCaller) {
                ended(s, if (input.elsewhere) CallEndReason.ANSWERED_ELSEWHERE else CallEndReason.FAILED, emptyList())
            } else CallStep(s)
        CallInput.LocalHangup -> when (s.phase) {
            CallPhase.INCOMING -> ended(s, CallEndReason.DECLINED, listOf(CallEffect.SendDecline))
            CallPhase.OUTGOING -> ended(s, CallEndReason.CANCELLED, listOf(CallEffect.SendHangup(false)))
            CallPhase.CONNECTING, CallPhase.ACTIVE, CallPhase.RECONNECTING ->
                ended(s, CallEndReason.COMPLETED, listOf(CallEffect.SendHangup(false)))
            else -> CallStep(s)
        }
        is CallInput.RemoteEnded -> if (s.isLive) ended(s, endReasonOf(input.reason), emptyList()) else CallStep(s)
        is CallInput.IceConnected ->
            if (s.phase == CallPhase.CONNECTING || s.phase == CallPhase.RECONNECTING) CallStep(
                s.copy(phase = CallPhase.ACTIVE, deadlineMs = null, activeSinceMs = s.activeSinceMs ?: input.now),
                listOf(CallEffect.StopTicker),
            ) else CallStep(s)
        is CallInput.IceLost ->
            // В CONNECTING срок держит deadline; кратковременный disconnected при установке не считаем потерей связи.
            if (s.phase == CallPhase.ACTIVE) CallStep(
                s.copy(phase = CallPhase.RECONNECTING, deadlineMs = input.now + RECONNECT_TIMEOUT_MS, lastRestartMs = input.now),
                buildList {
                    if (s.isCaller) add(CallEffect.IceRestart)
                    add(CallEffect.StartTicker)
                },
            ) else CallStep(s)
        is CallInput.Tick -> tick(s, input.now)
        is CallInput.Snapshot ->
            if (!input.exists && (s.phase == CallPhase.OUTGOING || s.phase == CallPhase.INCOMING || s.phase == CallPhase.CONNECTING ||
                    s.phase == CallPhase.ACTIVE || s.phase == CallPhase.RECONNECTING)) ended(s, CallEndReason.UNKNOWN, emptyList())
            else CallStep(s)
        CallInput.Reset -> if (s.phase == CallPhase.ENDED) CallStep(CallState()) else CallStep(s)
    }

    private fun tick(s: CallState, now: Long): CallStep {
        val deadline = s.deadlineMs
        if (s.phase == CallPhase.OUTGOING && deadline != null && now >= deadline) {
            return ended(s, CallEndReason.MISSED, listOf(CallEffect.SendHangup(false)))
        }
        if (s.phase == CallPhase.INCOMING && deadline != null && now >= deadline) {
            return ended(s, CallEndReason.MISSED, emptyList())
        }
        if ((s.phase == CallPhase.CONNECTING || s.phase == CallPhase.RECONNECTING) && deadline != null && now >= deadline) {
            return ended(s, CallEndReason.FAILED, listOf(CallEffect.SendHangup(true)))
        }
        if (s.phase == CallPhase.RECONNECTING && s.isCaller && now - s.lastRestartMs >= RESTART_INTERVAL_MS) {
            return CallStep(s.copy(lastRestartMs = now), listOf(CallEffect.IceRestart))
        }
        return CallStep(s)
    }

    private fun ended(s: CallState, reason: CallEndReason, effects: List<CallEffect>): CallStep = CallStep(
        s.copy(phase = CallPhase.ENDED, endReason = reason, deadlineMs = null),
        effects + listOf(CallEffect.StopTicker, CallEffect.CloseSession),
    )
}
