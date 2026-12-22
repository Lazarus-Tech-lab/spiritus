package ru.spiritus.android.ui.chats

import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CommentThreadResponse
import ru.spiritus.android.ui.parseInstant

/**
 * Лента чатов вместе со строками «Комментарии канала» (#253): строка встаёт по времени последнего
 * комментария среди незакреплённых чатов. Каналы без комментариев не показываем; строка старше всех
 * загруженных чатов ждёт следующих страниц ([hasMore]).
 */
internal fun withCommentThreads(chats: List<ChatResponse>, threads: List<CommentThreadResponse>, hasMore: Boolean): List<Any> {
    if (threads.isEmpty()) return chats
    val pending = threads.mapNotNull { t -> parseInstant(t.lastComment?.createdAt)?.let { it to t } }.sortedByDescending { it.first }.toMutableList()
    val out = ArrayList<Any>(chats.size + pending.size)
    for (chat in chats) {
        val time = parseInstant(chat.lastMessage?.createdAt)
        if (!chat.isPinned && time != null) while (pending.isNotEmpty() && pending.first().first > time) out += pending.removeAt(0).second
        out += chat
    }
    if (!hasMore) pending.mapTo(out) { it.second }
    return out
}
