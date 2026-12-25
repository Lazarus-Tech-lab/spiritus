package ru.spiritus.android.call

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS
import android.telecom.TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE
import android.telecom.TelecomManager.PRESENTATION_ALLOWED
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.core.call.CallPhase
import ru.spiritus.android.core.call.TelecomAction
import ru.spiritus.android.core.call.TelecomPolicy

/**
 * #473: подписан на [CallManager.ui] и ведёт self-managed [SpiritusConnection] за фазой звонка.
 * Любая ошибка Telecom — фолбэк: для этого звонка Telecom больше не трогаем, остальной путь работает как раньше.
 * Выключено в настройках — не делает ничего.
 */
class TelecomBridge(
    context: Context,
    private val calls: CallManager,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val ctx = context.applicationContext
    private val handle = PhoneAccountHandle(ComponentName(ctx, SpiritusConnectionService::class.java), "spiritus_calls")
    private var registered = false

    // Всё ниже — только с главного потока (scope и колбэки Telecom).
    private var connection: SpiritusConnection? = null
    private var failed = false
    private var requested = false
    private var timeout: Job? = null

    init {
        instance = this
        scope.launch {
            var prev = CallPhase.IDLE
            calls.ui.collect { st ->
                runCatching {
                    val phase = st.phase
                    if (phase == CallPhase.IDLE || TelecomPolicy.isNewCall(prev, phase)) {
                        timeout?.cancel(); connection = null
                        failed = false; requested = false
                    }
                    if ((phase == CallPhase.INCOMING || phase == CallPhase.OUTGOING) && !requested) {
                        val use = TelecomPolicy.shouldUse(settings.callSystemIntegration.first(), Build.VERSION.SDK_INT, failed)
                        if (use) request(phase == CallPhase.INCOMING, st.peerName, st.callId)
                    }
                    when (val a = TelecomPolicy.action(prev, phase, st.endReason, calls.endedLocally)) {
                        TelecomAction.None -> Unit
                        TelecomAction.Ringing -> Unit // Connection создаётся уже в состоянии ringing
                        TelecomAction.Dialing -> connection?.setDialing()
                        TelecomAction.Active -> connection?.setActive()
                        is TelecomAction.Disconnect -> {
                            connection?.finish(a.cause)
                            connection = null
                            timeout?.cancel()
                        }
                    }
                }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    onSystemFailed("collect: ${it.message}")
                }
                prev = st.phase
            }
        }
    }

    private fun request(incoming: Boolean, name: String, callId: String?) {
        requested = true
        try {
            val tm = ctx.getSystemService(TelecomManager::class.java) ?: error("нет TelecomManager")
            if (!registered) {
                tm.registerPhoneAccount(
                    PhoneAccount.builder(handle, "Spiritus")
                        .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                        .addSupportedUriScheme("spiritus")
                        .build(),
                )
                registered = true
            }
            val address = Uri.fromParts("spiritus", callId ?: name.ifBlank { "call" }, null)
            if (incoming) {
                tm.addNewIncomingCall(handle, Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, address)
                })
            } else {
                tm.placeCall(address, Bundle().apply {
                    putParcelable(EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    putBundle(EXTRA_OUTGOING_CALL_EXTRAS, Bundle())
                })
            }
            timeout?.cancel()
            timeout = scope.launch {
                delay(TelecomPolicy.CONNECTION_TIMEOUT_MS)
                if (connection == null) onSystemFailed("нет onCreateConnection за ${TelecomPolicy.CONNECTION_TIMEOUT_MS} мс")
            }
        } catch (t: Throwable) {
            onSystemFailed("request: ${t.message}", t)
        }
    }

    /** Вызывается [SpiritusConnectionService] на главном потоке; null — звонка нет или Telecom не нужен. */
    fun onConnectionCreated(address: Uri?, incoming: Boolean): SpiritusConnection? {
        val st = calls.ui.value
        if (failed || !st.phase.let { it != CallPhase.IDLE && it != CallPhase.ENDED }) return null
        timeout?.cancel()
        val c = SpiritusConnection(this)
        if (address != null) c.setAddress(address, PRESENTATION_ALLOWED)
        if (st.peerName.isNotBlank()) c.setCallerDisplayName(st.peerName, PRESENTATION_ALLOWED)
        if (incoming) c.setRinging() else c.setDialing()
        // Фаза могла уйти вперёд, пока система создавала соединение.
        if (st.phase == CallPhase.ACTIVE || st.phase == CallPhase.RECONNECTING) c.setActive()
        connection = c
        return c
    }

    fun onSystemFailed(msg: String, t: Throwable? = null) {
        AppLog.w("call", "telecom: фолбэк на обычный путь ($msg)", t)
        failed = true
        timeout?.cancel()
        connection?.let { runCatching { it.setDisconnected(android.telecom.DisconnectCause(android.telecom.DisconnectCause.OTHER)); it.destroy() } }
        connection = null
    }

    fun onSystemAnswer() {
        if (TelecomPolicy.shouldAccept(calls.ui.value.phase)) calls.accept()
    }

    fun onSystemHangup() {
        if (TelecomPolicy.shouldHangup(calls.ui.value.phase)) calls.hangup()
    }

    fun onSystemHold(held: Boolean) = calls.onSystemHold(held)

    companion object {
        @Volatile var instance: TelecomBridge? = null
            private set
    }
}
