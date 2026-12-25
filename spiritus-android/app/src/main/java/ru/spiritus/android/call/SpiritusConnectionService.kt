package ru.spiritus.android.call

import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.PhoneAccountHandle
import ru.spiritus.android.core.AppLog

/** #473: Telecom создаёт наши соединения; логика — в [TelecomBridge] (если его нет — отказ, звонок идёт по обычному пути). */
class SpiritusConnectionService : ConnectionService() {
    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?): Connection =
        create(request, incoming = true)

    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?): Connection =
        create(request, incoming = false)

    override fun onCreateIncomingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        TelecomBridge.instance?.onSystemFailed("incoming failed")
    }

    override fun onCreateOutgoingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        TelecomBridge.instance?.onSystemFailed("outgoing failed")
    }

    private fun create(request: ConnectionRequest?, incoming: Boolean): Connection {
        val bridge = TelecomBridge.instance
        val c = bridge?.onConnectionCreated(request?.address, incoming)
        if (c == null) {
            AppLog.w("call", "telecom: нет bridge/звонка, отказ")
            return Connection.createFailedConnection(android.telecom.DisconnectCause(android.telecom.DisconnectCause.ERROR))
        }
        return c
    }
}
