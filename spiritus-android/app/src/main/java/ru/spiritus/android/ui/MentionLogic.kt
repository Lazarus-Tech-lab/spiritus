package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import ru.spiritus.android.data.ParticipantResponse

/**
 * Чистая логика упоминаний @ник (#27): поиск активного токена под курсором в поле ввода,
 * подсветка уже отправленных упоминаний по участникам чата и фильтрация подсказок.
 * Правила токена совпадают с серверным MentionParser (#25): «@» не после символа ника
 * (e-mail — не упоминание), ник — максимальная последовательность [A-Za-z0-9_].
 * Без Compose/Android-зависимостей — покрыто unit-тестами.
 */

/** Активный ввод упоминания: диапазон токена [start, end) в тексте и набранный запрос без «@». */
data class ActiveMention(val start: Int, val end: Int, val query: String)

/** Упоминание в готовом тексте: диапазон с «@» и пользователь, чей username совпал. */
data class MentionSpan(val start: Int, val end: Int, val userId: String, val username: String)

private fun isMentionChar(c: Char): Boolean =
    c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_'

/**
 * Активный токен упоминания, заканчивающийся у курсора (или вокруг него при правке середины):
 * идём влево от курсора по символам ника; встречный «@» валиден, если перед ним не символ ника.
 */
fun findActiveMention(text: String, cursor: Int): ActiveMention? {
    val cur = cursor.coerceIn(0, text.length)
    var start = cur
    while (start > 0 && isMentionChar(text[start - 1])) start--
    if (start == 0 || text[start - 1] != '@') return null
    val at = start - 1
    if (at > 0 && isMentionChar(text[at - 1])) return null // e-mail и т.п.
    var end = cur
    while (end < text.length && isMentionChar(text[end])) end++
    return ActiveMention(at, end, text.substring(start, cur))
}

/** Подсветка в пузыре: все @токены, совпадающие (без учёта регистра) с username участников. */
fun findMentionSpans(body: String, participants: List<ParticipantResponse>): List<MentionSpan> {
    if (body.isEmpty() || participants.isEmpty()) return emptyList()
    val byUsername = participants.associateBy { it.username.lowercase() }
    val out = mutableListOf<MentionSpan>()
    var i = 0
    while (i < body.length) {
        if (body[i] == '@' && (i == 0 || !isMentionChar(body[i - 1]))) {
            var j = i + 1
            while (j < body.length && isMentionChar(body[j])) j++
            if (j > i + 1) {
                val token = body.substring(i + 1, j)
                val participant = byUsername[token.lowercase()]
                if (participant != null) {
                    out += MentionSpan(i, j, participant.userId, participant.username)
                }
            }
            i = j
        } else {
            i++
        }
    }
    return out
}

/**
 * Кандидаты подсказки: участники кроме себя; пустой запрос — все (в исходном порядке),
 * иначе сначала префиксы username, затем displayName, затем вхождения. Не больше [limit].
 */
fun filterMentionCandidates(
    participants: List<ParticipantResponse>,
    selfId: String?,
    query: String,
    limit: Int = 8
): List<ParticipantResponse> {
    val others = participants.filter { it.userId != selfId }
    val q = query.trim().lowercase()
    if (q.isEmpty()) return others.take(limit)
    fun rank(p: ParticipantResponse): Int = when {
        p.username.lowercase().startsWith(q) -> 0
        p.displayName.lowercase().startsWith(q) -> 1
        p.username.lowercase().contains(q) -> 2
        p.displayName.lowercase().contains(q) -> 3
        else -> Int.MAX_VALUE
    }
    return others.map { it to rank(it) }
        .filter { it.second != Int.MAX_VALUE }
        .sortedBy { it.second }
        .map { it.first }
        .take(limit)
}
