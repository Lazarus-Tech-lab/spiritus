package ru.spiritus.android

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.spiritus.android.core.AccountStore
import ru.spiritus.android.core.CacheCleaner
import ru.spiritus.android.core.SessionStore
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.core.outbox.OutboxWork
import ru.spiritus.android.data.ApiClient
import ru.spiritus.android.data.CertMonitor
import ru.spiritus.android.data.ChatRepository

/** Manual DI container: one ApiClient + stores per process. */
class AppContainer(context: Context) {
    val settings = SettingsStore(context)
    val sessions = SessionStore(context)
    /** #492: аккаунты на устройстве (сервер+пользователь), активный — один. */
    val accounts = AccountStore(context)
    val certMonitor = CertMonitor(context.applicationContext)
    val api = ApiClient(context.applicationContext, settings, sessions, accounts, certMonitor)
    /** #31: слой Repository — cache-first чтение и очередь исходящих. */
    val repo = ChatRepository(context.applicationContext, api, settings)
    /** #467: голосовой звонок 1:1 (единственный на процесс). */
    val calls = ru.spiritus.android.call.CallManager(context.applicationContext, api, sessions, settings)
    /** #533: единственный in-app SSE-поток (без демона) — процесс-скоуп, держатели UI/CALL. */
    val inAppSse = ru.spiritus.android.data.InAppSse(api, settings, calls)
}

open class SpiritusApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // #87: журнал для отладки (файл с ротацией + падения процесса).
        ru.spiritus.android.core.AppLog.init(this)
        // #330: сохранённая скорость голосовых — до первого показа пузырей.
        ru.spiritus.android.ui.chat.VoicePlayer.init(this)
        container = AppContainer(this)
        // #31: строки, не отправленные до убийства процесса, доработает воркер (ждёт сети).
        OutboxWork.schedule(this)
        // #24: автоочистка кэша старше N дней — на старте процесса (не чаще раза в 6 ч).
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
            .launch { runCatching { CacheCleaner.autoClean(this@SpiritusApp, container.settings) } }
        watchNetwork()
    }

    /**
     * #261: появилась сеть — сразу проталкиваем очередь исходящих в процессе. Воркер WorkManager
     * после неудачи ждёт экспоненциальный backoff (30 с → 60 с → …), и «Отправляется…» висели.
     */
    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        runCatching {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    scope.launch { runCatching { container.repo.flush() } }
                }
            })
        }
    }
}
