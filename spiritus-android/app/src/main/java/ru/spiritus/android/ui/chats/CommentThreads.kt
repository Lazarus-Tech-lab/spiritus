package ru.spiritus.android.ui.chats

import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CommentThreadResponse

/**
 * Лента чатов вместе со строками «Комментарии канала» (#253, #45): строка встаёт **сразу под своим
 * каналом** и в ленте соединена с ним линией. Показывается для каждого канала, который вернул сервер
 * (владелец или администратор), даже без комментариев. Канал ещё не подгружен — строка ждёт его
 * страницы. [hasMore] оставлен для совместимости вызова.
 */
internal fun withCommentThreads(chats: List<ChatResponse>, threads: List<CommentThreadResponse>, @Suppress("UNUSED_PARAMETER") hasMore: Boolean): List<Any> {
    if (threads.isEmpty()) return chats
    val byChat = threads.associateBy { it.chatId }
    val out = ArrayList<Any>(chats.size + threads.size)
    for (chat in chats) {
        out += chat
        byChat[chat.id]?.let { out += it }
    }
    return out
}
