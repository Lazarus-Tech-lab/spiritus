package ru.spiritus.android.ui

import android.app.Activity
import android.view.WindowManager
import ru.spiritus.android.data.MessageResponse

/**
 * Вливает свежую первую страницу истории в уже открытую (и возможно пролистанную) ленту (#100):
 * известные сообщения обновляются по id, новые добавляются в конец, а загруженные вверх
 * старые страницы не выбрасываются. Пустая лента просто принимает страницу целиком.
 */
fun mergeTimeline(existing: List<MessageResponse>, fresh: List<MessageResponse>): List<MessageResponse> {
    if (existing.isEmpty()) return fresh
    val byId = fresh.associateBy { it.id }
    val known = existing.map { it.id }.toSet()
    return existing.map { byId[it.id] ?: it } + fresh.filter { it.id !in known }
}

/** #69: для SECRET-чата окно помечается FLAG_SECURE (скриншоты/запись/превью в «Недавних» скрыты). */
fun requiresSecureFlag(chatType: String?): Boolean = chatType == "SECRET"

/** #69: включить/снять FLAG_SECURE на окне (экраны чата и поиска по SECRET). */
fun setSecureWindow(activity: Activity?, secure: Boolean) {
    val w = activity?.window ?: return
    if (secure) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}

/**
 * #349: первое непрочитанное — чужое сообщение позже моей отметки прочтения [readAt] (ISO-8601).
 * Сравнение — как моменты времени: у строк сервера разное число знаков дробной части. null — непрочитанных нет
 * (или отметки нет — чат ещё не открывался, тогда открываем как обычно).
 */
fun firstUnreadId(messages: List<ru.spiritus.android.data.MessageResponse>, selfId: String?, readAt: String?): String? {
    val mark = readAt?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() } ?: return null
    return messages.firstOrNull { m ->
        !m.deleted && m.senderId != selfId && (runCatching { java.time.Instant.parse(m.createdAt) }.getOrNull()?.isAfter(mark) == true)
    }?.id
}


/**
 * #679: первое непрочитанное в ленте темы — [unreadCount]-е с конца чужое неудалённое сообщение
 * (у темы есть только счётчик непрочитанных, а не отметка прочтения). Счётчик больше загруженного —
 * самое раннее чужое из загруженных. null — непрочитанных нет.
 */
fun firstUnreadIdByCount(messages: List<ru.spiritus.android.data.MessageResponse>, selfId: String?, unreadCount: Long): String? {
    if (unreadCount <= 0) return null
    val foreign = messages.filter { !it.deleted && it.senderId != selfId }
    if (foreign.isEmpty()) return null
    return foreign[(foreign.size - unreadCount.coerceAtMost(foreign.size.toLong()).toInt())].id
}

/** #679: индекс в списке, куда вставить полоску «Непрочитанные сообщения» (перед сообщением [boundaryId]). */
fun unreadDividerIndex(keys: List<String>, boundaryId: String?): Int? =
    boundaryId?.let { keys.indexOf(it) }?.takeIf { it >= 0 }

/**
 * #679: все непрочитанные помещаются на экран — при прокрутке к низу полоска (позиция [dividerPos])
 * уже видна целиком ([firstCompletelyVisible] — первая полностью видимая позиция ленты); тогда остаёмся внизу.
 */
fun unreadFitsOnScreen(firstCompletelyVisible: Int, dividerPos: Int): Boolean =
    firstCompletelyVisible >= 0 && dividerPos >= firstCompletelyVisible

/** #679: при входе без непрочитанных — вниз, если последнее сообщение не то, что было при уходе (пришло новое). */
fun hasNewSinceLeave(lastSeenId: String?, currentLastId: String?): Boolean =
    lastSeenId != null && currentLastId != null && lastSeenId != currentLastId
