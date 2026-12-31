package ru.spiritus.android.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Черновики сообщений (#258, A7): разметка поля ввода по чату, локально на устройстве, отдельно
 * для каждого сервера. Пустой черновик удаляется. [changes] растёт на каждое изменение — по нему
 * перерисовывается «Черновик: …» в ленте чатов (счётчик, а не Unit: StateFlow не повторяет значение).
 * В SECRET-чатах черновики не храним — на диске они лежали бы открытым текстом.
 */
object Drafts {
    private const val PREFS = "drafts"
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    /** #621: с темой — `server|chat|topic`; без темы ключ прежний `server|chat` (старые черновики не теряем). */
    fun key(serverId: String?, chatId: String, topicId: String? = null) =
        "${serverId ?: "_"}|$chatId" + (if (topicId != null) "|$topicId" else "")

    /** Что сохраняем: хвостовые пробелы и переводы строк не считаются текстом. */
    fun normalize(markdown: String): String = markdown.trimEnd()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, serverId: String?, chatId: String, topicId: String? = null): String? =
        prefs(context).getString(key(serverId, chatId, topicId), null)?.takeIf { it.isNotBlank() }

    fun set(context: Context, serverId: String?, chatId: String, markdown: String, topicId: String? = null) {
        val value = normalize(markdown)
        val k = key(serverId, chatId, topicId)
        val p = prefs(context)
        val old = p.getString(k, null).orEmpty()
        if (old == value) return
        if (value.isBlank()) p.edit().remove(k).apply() else p.edit().putString(k, value).apply()
        _changes.value += 1
    }

    fun clear(context: Context, serverId: String?, chatId: String, topicId: String? = null) = set(context, serverId, chatId, "", topicId)
}
