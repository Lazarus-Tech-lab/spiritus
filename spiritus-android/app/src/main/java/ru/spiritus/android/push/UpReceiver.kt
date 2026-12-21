package ru.spiritus.android.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.SpiritusApp

/**
 * Приёмник UnifiedPush (#11): REGISTER_RESULT от дистрибьютора и MESSAGE (.ping).
 * Экспорт нужен — шлёт дистрибьютор; интенты приходят только от приложений на устройстве.
 */
class UpReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? SpiritusApp ?: return
        when (intent.action) {
            UnifiedPush.ACTION_REGISTER_RESULT -> {
                val endpoint = intent.getStringExtra(UnifiedPush.EXTRA_ENDPOINT_URL)?.trim()?.takeIf { it.isNotEmpty() }
                if (endpoint == null) {
                    ru.spiritus.android.core.AppLog.w(TAG, "REGISTER_RESULT без endpoint — игнорируем")
                    return
                }
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.container.settings.savePushEndpoint(endpoint)
                        // Перевешиваем endpoint на сервере Spiritus (если юзер залогинен).
                        runCatching {
                            val distributor = app.container.settings.pushDistributor.first()
                            val reg = app.container.api.registerPushEndpoint(endpoint, distributor)
                            app.container.settings.setPushRegistrationId(reg.id)
                        }.onFailure { ru.spiritus.android.core.AppLog.w(TAG, "registerPushEndpoint не удался: ${it.message}") }
                    } finally {
                        pending.finish()
                    }
                }
            }

            UnifiedPush.ACTION_MESSAGE -> {
                // v1: уведомление рисует дистрибьютор, свой не показываем (не дублируем).
                val ping = parsePushPing(intent.getStringExtra(UnifiedPush.EXTRA_MESSAGE))
                ru.spiritus.android.core.AppLog.i(TAG, "push ping: chat=${ping?.chatId} message=${ping?.messageId}")
            }
        }
    }

    companion object {
        private const val TAG = "UpReceiver"
    }
}