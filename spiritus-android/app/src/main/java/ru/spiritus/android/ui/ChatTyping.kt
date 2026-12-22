package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import ru.spiritus.android.data.ParticipantResponse

/** «печатает…» показываем столько после последнего события (лента и список чатов; клиент шлёт раз в 4 с). */
const val TYPING_SHOW_MS = 6_000L

/**
 * Подпись «печатает…» (#60): для шапки открытого чата и строки в списке чатов.
 * Чистая функция без Compose/Android — покрыта юнит-тестом (ChatTypingTest).
 * Правила: DIRECT/SECRET — «печатает…» без имени; одно имя — «Аня печатает…»;
 * два — «Аня и Борис печатают…»; три и больше — «Аня и ещё N печатают…» (N через plurals);
 * пустое/неизвестное имя — «Кто-то печатает…». Пустой список → null (подпись не показывать).
 */

/**
 * Готовые строки/формы. Собираются один раз через [typingStrings] — из @Composable-контекста
 * (stringResource/plurals нельзя прятать в лямбду: компилятор ругается на вложенный composable-вызов).
 */
class TypingStrings(
    val plain: String,
    val named: (String) -> String,
    val pair: (String, String) -> String,
    /** «<имя> и ещё N печатают…» — N уже с учётом plurals. */
    val more: (String, Int) -> String,
    val someone: String,
)

/** [names] — имена печатающих (порядок — по появлению в чате). Пустые/неизвестные не показываем. */
fun typingLabel(names: List<String?>, isPrivate: Boolean, res: TypingStrings): String? {
    if (names.isEmpty()) return null
    val r = res
    if (isPrivate) return r.plain
    val known = names.mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }.distinct()
    return when {
        known.isEmpty() -> r.someone
        known.size == 1 -> r.named(known[0])
        known.size == 2 -> r.pair(known[0], known[1])
        else -> r.more(known[0], known.size - 1)
    }
}

/**
 * Имена печатающих по участникиам чата: displayName, если пусто — username;
 * нет в списке участников — null (тогда подпись «Кто-то печатает…»).
 * null в результате = id печатает, но имени нет (не-участник — чужое имя не подставляем).
 */
fun typingNames(
    typingIds: Collection<String>,
    participants: List<ParticipantResponse>?,
): List<String?> = typingIds.map { id ->
    participants?.firstOrNull { it.userId == id }?.let { it.displayName.ifBlank { it.username } }
}
