package ru.spiritus.android.push

import android.content.Context
import android.content.Intent

/**
 * Протокол UnifiedPush (#11). ВСЕ константы протокола — только здесь:
 * если конкретный дистрибьютор (например ntfy) расходится с ними, правим один этот файл.
 * TODO(#11): ACTION_REGISTER_RESULT/EXTRA_MESSAGE сверить вручную с дистрибьютором
 * (https://unifiedpush.org/developers/api/) — в CI протокол не проверить.
 */
object UnifiedPush {
    /** Интент дистрибьютору: зареистрировать endpoint этой установки приложения. */
    const val ACTION_REGISTER = "on.unifiedpush.action.REGISTER"

    /** Дистрибьютор шлёт нам результат регистрации (endpoint URL установки). */
    const val ACTION_REGISTER_RESULT = "on.unifiedpush.action.REGISTER_RESULT"

    /** Дистрибьютор шлёт нам новое сообщение (payload — .ping). */
    const val ACTION_MESSAGE = "on.unifiedpush.action.MESSAGE"

    /** Экстры ACTION_REGISTER: id endpoint'а этой установки и данные приложения. */
    const val EXTRA_ENDPOINT = "endpoint"
    const val EXTRA_APP_ID = "app_id"
    const val EXTRA_APP_NAME = "app_name"

    /** Экстра ACTION_REGISTER_RESULT: полный URL endpoint'а, который выдал дистрибьютор. */
    const val EXTRA_ENDPOINT_URL = "endpoint"

    /** Экстра ACTION_MESSAGE: JSON-payload сообщения (у нас {"chatId","messageId"}). */
    const val EXTRA_MESSAGE = "message"

    /** Имя приложения по умолчанию для ACTION_REGISTER (app_name). */
    const val APP_NAME_FALLBACK = "Spiritus"

    /**
     * Доступные дистрибьюторы: пара (метка, package). На Android 11+ видны только при
     * объявленном <queries> в манифесте (action REGISTER).
     */
    fun findDistributors(context: Context): List<Pair<String, String>> =
        context.packageManager
            .queryIntentActivities(Intent(ACTION_REGISTER), 0)
            .asSequence()
            .map { it.loadLabel(context.packageManager).toString() to (it.activityInfo?.packageName ?: "") }
            .distinctBy { it.second }
            .filterNot { it.second == context.packageName }
            .sortedBy { it.first.lowercase() }
            .toList()

    /** Интент регистрации конкретному дистрибьютору. */
    fun buildRegisterIntent(distributorPackage: String, endpointId: String, appId: String, appName: String): Intent =
        Intent(ACTION_REGISTER)
            .setPackage(distributorPackage)
            .putExtra(EXTRA_ENDPOINT, endpointId)
            .putExtra(EXTRA_APP_ID, appId)
            .putExtra(EXTRA_APP_NAME, appName)
}