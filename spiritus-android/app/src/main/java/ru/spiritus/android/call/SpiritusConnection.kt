package ru.spiritus.android.call

import android.telecom.Connection
import android.telecom.DisconnectCause
import ru.spiritus.android.core.call.TelecomCause

/** #473: self-managed соединение; состояние ведёт [TelecomBridge] за фазой звонка, системные кнопки — в [CallManager]. */
class SpiritusConnection(private val bridge: TelecomBridge) : Connection() {
    init {
        connectionProperties = connectionProperties or PROPERTY_SELF_MANAGED
        connectionCapabilities = connectionCapabilities or CAPABILITY_SUPPORT_HOLD or CAPABILITY_HOLD
        audioModeIsVoip = true
    }

    override fun onAnswer() = bridge.onSystemAnswer()
    override fun onAnswer(videoState: Int) = bridge.onSystemAnswer()
    override fun onReject() = bridge.onSystemHangup()
    override fun onDisconnect() = bridge.onSystemHangup()
    override fun onAbort() = bridge.onSystemHangup()
    override fun onHold() {
        bridge.onSystemHold(true)
        setOnHold()
    }
    override fun onUnhold() {
        bridge.onSystemHold(false)
        setActive()
    }

    fun finish(cause: TelecomCause) {
        val code = when (cause) {
            TelecomCause.LOCAL -> DisconnectCause.LOCAL
            TelecomCause.REMOTE -> DisconnectCause.REMOTE
            TelecomCause.REJECTED -> DisconnectCause.REJECTED
            TelecomCause.MISSED -> DisconnectCause.MISSED
            TelecomCause.BUSY -> DisconnectCause.BUSY
            TelecomCause.CANCELED -> DisconnectCause.CANCELED
            TelecomCause.ERROR -> DisconnectCause.ERROR
            TelecomCause.ANSWERED_ELSEWHERE ->
                if (android.os.Build.VERSION.SDK_INT >= 28) DisconnectCause.ANSWERED_ELSEWHERE else DisconnectCause.REMOTE
            TelecomCause.OTHER -> DisconnectCause.OTHER
        }
        setDisconnected(DisconnectCause(code))
        destroy()
    }
}
