package ru.spiritus.android.core

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * #492 (эпик #491): аккаунт на устройстве — пара `(serverId, userId)`.
 * На одном сервере может быть несколько аккаунтов; активен всегда один.
 * Id детерминирован: повторный вход той же пары не дублирует запись.
 */
@Serializable
data class AccountConfig(
    val id: String,
    val serverId: String,
    val userId: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String? = null,
    val lastActiveAt: String? = null
) {
    companion object {
        fun idOf(serverId: String, userId: String) = "$serverId:$userId"
    }
}

/**
 * Список аккаунтов и активный — JSON в отдельном DataStore (`spiritus_accounts`).
 * Все мутации — одним `edit` (атомарно); изоляция Room/push/outbox по аккаунтам — #493.
 */
class AccountStore(context: Context) {
    private val Context.dataStore by preferencesDataStore(name = "spiritus_accounts")
    private val ds = context.applicationContext.dataStore

    private val json = Json { ignoreUnknownKeys = true }
    private val accountsKey = stringPreferencesKey("accounts_json")
    private val activeKey = stringPreferencesKey("active_account_id")

    val accounts: Flow<List<AccountConfig>> = ds.data.map { prefs ->
        val raw = prefs[accountsKey] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<AccountConfig>>(raw) }.getOrDefault(emptyList())
    }
    val activeAccountId: Flow<String?> = ds.data.map { it[activeKey] }

    suspend fun accountsOnce(): List<AccountConfig> = accounts.first()

    /** Активный аккаунт; null — если не выбран или запись пропала. */
    suspend fun activeOnce(): AccountConfig? {
        val id = activeAccountId.first() ?: return null
        return accountsOnce().firstOrNull { it.id == id }
    }

    suspend fun forServer(serverId: String): List<AccountConfig> =
        accountsOnce().filter { it.serverId == serverId }

    suspend fun byId(id: String): AccountConfig? = accountsOnce().firstOrNull { it.id == id }

    /**
     * Добавить или обновить аккаунт `(serverId, userId)`; существующий не дублируется.
     * [touch] — обновить lastActiveAt (вход/переключение).
     */
    suspend fun upsertBy(
        serverId: String,
        userId: String,
        displayName: String,
        username: String,
        avatarUrl: String? = null,
        touch: Boolean = true
    ): AccountConfig {
        val id = AccountConfig.idOf(serverId, userId)
        var result: AccountConfig? = null
        ds.edit { prefs ->
            val list = decode(prefs[accountsKey]).toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            val old = list.getOrNull(idx)
            val acc = AccountConfig(
                id = id,
                serverId = serverId,
                userId = userId,
                displayName = displayName.ifBlank { old?.displayName.orEmpty() },
                username = username.ifBlank { old?.username.orEmpty() },
                avatarUrl = avatarUrl ?: old?.avatarUrl,
                lastActiveAt = if (touch) Instant.now().toString() else (old?.lastActiveAt)
            )
            if (idx >= 0) list[idx] = acc else list += acc
            result = acc
            prefs[accountsKey] = json.encodeToString(list)
        }
        return result!!
    }

    /** Обновить отображаемые данные после /users/me (имя, аватар). */
    suspend fun updateProfile(id: String, displayName: String, username: String, avatarUrl: String?) {
        ds.edit { prefs ->
            val list = decode(prefs[accountsKey]).toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx < 0) return@edit
            list[idx] = list[idx].copy(
                displayName = displayName.ifBlank { list[idx].displayName },
                username = username.ifBlank { list[idx].username },
                avatarUrl = avatarUrl ?: list[idx].avatarUrl
            )
            prefs[accountsKey] = json.encodeToString(list)
        }
    }

    suspend fun setActive(id: String) = ds.edit { it[activeKey] = id }

    suspend fun clearActive() = ds.edit { it.remove(activeKey) }

    /** Удалить аккаунт; если он был активным — сбросить активный. */
    suspend fun remove(id: String) = ds.edit { prefs ->
        val list = decode(prefs[accountsKey]).filterNot { it.id == id }
        prefs[accountsKey] = json.encodeToString(list)
        if (prefs[activeKey] == id) prefs.remove(activeKey)
    }

    private fun decode(raw: String?): List<AccountConfig> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AccountConfig>>(raw) }.getOrDefault(emptyList())
    }
}