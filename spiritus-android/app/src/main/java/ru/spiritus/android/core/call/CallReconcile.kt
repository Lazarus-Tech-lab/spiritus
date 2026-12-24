package ru.spiritus.android.core.call

/** Звонок пользователя с сервера (`GET /api/calls/active`) — он может быть и на другом его устройстве. */
data class ActiveCallInfo(val id: String, val direction: String, val state: String)

/** Что делать после сверки с сервером. */
enum class ReconcileAction {
    /** Ничего: чужой звонок (другое устройство) или всё совпадает. */
    IGNORE,
    /** Показать входящий (мы его пропустили из-за потери SSE). */
    SHOW_INCOMING,
    /** Звонок принят: звонящему — начать соединение, получателю — закрыть («принят на другом устройстве»). */
    MARK_ACCEPTED,
    /** Нашего звонка на сервере нет — завершить локально. */
    END_LOCAL,
}

object CallReconcile {
    /**
     * [act] — звонок с сервера или null. Звонок без локальной записи НЕ завершаем (hangup FAILED только
     * для звонков этого устройства): `/active` отдаёт звонок пользователя, он мог идти на другом устройстве.
     */
    fun decide(local: CallState, act: ActiveCallInfo?): ReconcileAction {
        val gone = act == null || act.state.equals("ENDED", true)
        if (local.isLive) {
            if (act == null || gone || act.id != local.callId) return ReconcileAction.END_LOCAL
            val active = act.state.equals("ACTIVE", true)
            return if (active && (local.phase == CallPhase.OUTGOING || local.phase == CallPhase.INCOMING)) ReconcileAction.MARK_ACCEPTED
            else ReconcileAction.IGNORE
        }
        if (act != null && !gone && act.direction.equals("IN", true) && act.state.equals("RINGING", true)) return ReconcileAction.SHOW_INCOMING
        return ReconcileAction.IGNORE
    }

    /** `call.accepted` с sid этого устройства у получателя — наше же принятие, закрывать звонок нельзя. */
    fun ignoreAccepted(local: CallState, acceptedSessionId: String?, mySessionId: String?): Boolean =
        !local.isCaller && acceptedSessionId != null && acceptedSessionId == mySessionId

    /**
     * #522: ответ `/active` запрошен до того, как появился текущий звонок — он устарел и не может его закрывать
     * (иначе запоздавший «звонков нет» сбросит только что начатый звонок).
     */
    fun isStale(requestedAtMs: Long, callCreatedAtMs: Long?): Boolean =
        callCreatedAtMs != null && callCreatedAtMs > requestedAtMs
}
