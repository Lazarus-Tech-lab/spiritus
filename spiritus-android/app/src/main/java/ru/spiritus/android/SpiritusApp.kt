package ru.spiritus.android

import android.app.Application
import android.content.Context
import ru.spiritus.android.core.SessionStore
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.data.ApiClient
import ru.spiritus.android.data.CertMonitor

/** Manual DI container: one ApiClient + stores per process. */
class AppContainer(context: Context) {
    val settings = SettingsStore(context)
    val sessions = SessionStore(context)
    val certMonitor = CertMonitor(context.applicationContext)
    val api = ApiClient(context.applicationContext, settings, sessions, certMonitor)
}

class SpiritusApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
