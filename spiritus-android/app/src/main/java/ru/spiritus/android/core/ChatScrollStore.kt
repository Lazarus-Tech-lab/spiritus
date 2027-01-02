package ru.spiritus.android.core

import android.content.Context

/** Позиция ленты чата (#152): id верхнего видимого сообщения и смещение внутри него. */
data class ScrollAnchor(val messageId: String, val offset: Int) {
    fun encode(): String = "$offset|$messageId"

    companion object {
        fun decode(raw: String?): ScrollAnchor? {
            if (raw.isNullOrBlank()) return null
            val sep = raw.indexOf('|')
            if (sep <= 0 || sep == raw.lastIndex) return null
            val offset = raw.substring(0, sep).toIntOrNull() ?: return null
            return ScrollAnchor(raw.substring(sep + 1), offset)
        }
    }
}

/**
 * Хранит последнюю позицию ленты по чатам. Позиция «у самого низа» не хранится —
 * чат открывается внизу, как обычно.
 */
object ChatScrollStore {
    private const val PREFS = "chat_scroll"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context, chatId: String): ScrollAnchor? =
        ScrollAnchor.decode(prefs(context).getString(chatId, null))

    fun save(context: Context, chatId: String, anchor: ScrollAnchor?) {
        val edit = prefs(context).edit()
        if (anchor == null) edit.remove(chatId) else edit.putString(chatId, anchor.encode())
        edit.apply()
    }

    /** #679: id последнего сообщения, которое было в ленте при уходе из чата (чтобы понять, что пришло новое). */
    fun loadLastSeen(context: Context, chatId: String): String? = prefs(context).getString("last:$chatId", null)

    fun saveLastSeen(context: Context, chatId: String, messageId: String?) {
        val edit = prefs(context).edit()
        if (messageId == null) edit.remove("last:$chatId") else edit.putString("last:$chatId", messageId)
        edit.apply()
    }

    fun clearAll(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
