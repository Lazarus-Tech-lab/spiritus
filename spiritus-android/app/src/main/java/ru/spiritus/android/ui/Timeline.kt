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

