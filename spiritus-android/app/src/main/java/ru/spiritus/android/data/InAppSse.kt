package ru.spiritus.android.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.call.CallManager
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.InAppSseLogic
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.core.SseHolder

/**
 * #533: SSE без демона живёт в процессе (не в `viewModelScope`), пока есть держатель:
 * UI (приложение на экране) или CALL (идёт звонок). Единственный in-app поток.
 */
class InAppSse(
    private val api: ApiClient,
    private val settings: SettingsStore,
    private val calls: CallManager,
) {
    enum class Holder(internal val h: SseHolder) { UI(SseHolder.UI), CALL(SseHolder.CALL) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val holders = linkedSetOf<SseHolder>()
    private var job: Job? = null

    fun acquire(holder: Holder) { if (holder == Holder.UI) { graceJob?.cancel(); graceJob = null }; holders.add(holder.h); sync() }

    fun release(holder: Holder) { holders.remove(holder.h); sync() }

    private var graceJob: Job? = null

    /** UI ушёл в фон: снять держателя через [delayMs] (в процесс-скоупе, переживает VM). */
    fun releaseAfter(holder: Holder, delayMs: Long) {
        graceJob?.cancel()
        graceJob = scope.launch { kotlinx.coroutines.delay(delayMs); release(holder) }
    }

    /** Выход/смена сервера/включение демона: пересмотреть, нужен ли поток. */
    fun sync() {
        scope.launch {
            val server = api.server
            val loggedIn = server != null && api.currentAccessToken() != null && settings.onboardingDone.first()
            val daemonOn = settings.daemonEnabled.first()
            val run = server != null && InAppSseLogic.shouldRun(holders, daemonOn, loggedIn)
            if (run && job == null) {
                val sse = SseClient(
                    api = api,
                    accessTokenProvider = { api.currentAccessToken() },
                    onUnauthorized = { api.refreshSession() },
                )
                AppLog.i("sse", "in-app stream start (daemon off) holders=$holders")
                job = scope.launch {
                    sse.stream(server!!).collect { event ->
                        when (event) {
                            // #467: сигналинг звонка — напрямую (буфер SseHub теряет пачку ICE), как в SseDaemonService.
                            is SseHub.SseEvent.Call -> calls.onSseCall(event.payload)
                            is SseHub.SseEvent.Connected -> { calls.onSseConnected(); SseHub.events.tryEmit(event) }
                            else -> SseHub.events.tryEmit(event)
                        }
                    }
                }
            } else if (!run && job != null) {
                job?.cancel(); job = null
                AppLog.i("sse", "in-app stream stop")
            }
        }
    }

    /** Logout / смена сервера или аккаунта: снять всех держателей и закрыть поток. */
    fun stopAll() {
        graceJob?.cancel(); graceJob = null
        holders.clear()
        job?.cancel(); job = null
    }
}
