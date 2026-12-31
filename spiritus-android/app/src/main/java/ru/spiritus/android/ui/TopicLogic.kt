package ru.spiritus.android.ui

import ru.spiritus.android.data.MessageResponse

/**
 * #424: чистая логика тем форума.
 * Сообщение принадлежит ленте [selected]: null — вся лента; General ([general]) — сообщения без темы
 * (`topicId == null`); обычная тема — только свой id.
 */
fun topicMatches(selected: String?, general: Boolean, messageTopicId: String?): Boolean = when {
    selected == null -> true
    // General: сообщения без темы; сервер мог бы вернуть и id General — принимаем оба.
    general -> messageTopicId == null || messageTopicId == selected
    else -> messageTopicId == selected
}

fun List<MessageResponse>.filterForTopic(selected: String?, general: Boolean): List<MessageResponse> =
    if (selected == null) this else filter { topicMatches(selected, general, it.topicId) }

/**
 * #676: добавить входящее сообщение (SSE, ответ на отправку, догрузка) в ленту [selected].
 * Чужая тема и дубликаты по id игнорируются — лента темы не смешивается с другими.
 */
fun List<MessageResponse>.withIncoming(m: MessageResponse, selected: String?, general: Boolean): List<MessageResponse> =
    if (!topicMatches(selected, general, m.topicId) || any { it.id == m.id }) this else this + m

/** #676: подменить сообщение по id (правка/реакция) — только если оно принадлежит ленте [selected]. */
fun List<MessageResponse>.withUpdated(m: MessageResponse, selected: String?, general: Boolean): List<MessageResponse> =
    if (!topicMatches(selected, general, m.topicId)) this else map { if (it.id == m.id) m else it }

/** Темой управляют (переименовать/закрыть/удалить) её автор и OWNER/ADMIN; General — никто. */
fun canManageTopic(role: String?, createdBy: String?, self: String?, general: Boolean): Boolean {
    if (general) return false
    if (role == "OWNER" || role == "ADMIN") return true
    return self != null && createdBy == self
}

/** #621: тема замьючена, если mutedUntil — ISO Instant в будущем (нет/битая/прошедшая дата — нет). */
fun isTopicMuted(mutedUntil: String?, now: java.time.Instant = java.time.Instant.now()): Boolean {
    if (mutedUntil.isNullOrBlank()) return false
    val until = runCatching { java.time.Instant.parse(mutedUntil) }.getOrNull() ?: return false
    return until.isAfter(now)
}

/** #621: пункты long-press темы — mute доступен всем, управление (rename/close/delete) — по правам. */
fun topicMenuActions(canManage: Boolean): List<String> =
    if (canManage) listOf("mute", "rename", "close", "delete") else listOf("mute")

/** Писать в тему: в открытой — любой участник, в закрытой — те, кто ей управляет (автор, OWNER/ADMIN). */
fun canPostInTopic(role: String?, createdBy: String?, self: String?, general: Boolean, closed: Boolean): Boolean =
    !closed || canManageTopic(role, createdBy, self, general)
