package ru.spiritus.android.core

import ru.spiritus.android.data.InlineResult
import ru.spiritus.android.ui.findActiveMention

/** #709: «@bot запрос» в поле ввода (как parseInlineTrigger в вебе). */
data class InlineTrigger(val botUsername: String, val query: String)

private val INLINE_TRIGGER = Regex("^@(\\w*bot) ([\\s\\S]*)$", RegexOption.IGNORE_CASE)

fun parseInlineTrigger(text: String): InlineTrigger? =
    INLINE_TRIGGER.matchEntire(text)?.let { InlineTrigger(it.groupValues[1], it.groupValues[2]) }

/** Текст поля для запроса: `@bot q`. */
fun inlineText(botUsername: String, query: String): String = "@${botUsername.trimStart('@')} $query"

val INLINE_TYPES = setOf("article", "photo", "gif", "document", "sticker")

/** Известные типы результатов; остальные пропускаем. */
fun filterInlineResults(results: List<InlineResult>): List<InlineResult> = results.filter { it.type in INLINE_TYPES }

/** Результат вместе с queryId своей страницы (сервер регистрирует результаты под queryId страницы). */
data class InlineItem(val queryId: String, val result: InlineResult)

fun tagInlineResults(results: List<InlineResult>, queryId: String): List<InlineItem> =
    filterInlineResults(results).map { InlineItem(queryId, it) }

/** Склейка страниц без дублей по `id`; у каждого результата остаётся queryId его страницы. */
fun appendInlineResults(existing: List<InlineItem>, page: List<InlineResult>, queryId: String): List<InlineItem> {
    val seen = existing.mapTo(HashSet()) { it.result.id }
    return existing + tagInlineResults(page, queryId).filter { seen.add(it.result.id) }
}

/** Какая панель над полем ввода сейчас уместна; панели не пересекаются. */
enum class ComposerPanelMode { NONE, MENTION, COMMAND, INLINE }

/**
 * Режим панели по тексту. [inlineAllowed] — bots включены, не SECRET, не правка, не «только чтение»;
 * [commandsKnown] — у чата есть команды ботов; [mentionsAllowed] — группа/канал.
 */
fun composerPanelMode(
    text: String, selection: Int, panelOpen: Boolean,
    inlineAllowed: Boolean, commandsKnown: Boolean, mentionsAllowed: Boolean,
): ComposerPanelMode = when {
    panelOpen -> ComposerPanelMode.NONE
    inlineAllowed && parseInlineTrigger(text) != null -> ComposerPanelMode.INLINE
    commandsKnown && commandPrefix(text) != null -> ComposerPanelMode.COMMAND
    mentionsAllowed && findActiveMention(text, selection) != null -> ComposerPanelMode.MENTION
    else -> ComposerPanelMode.NONE
}
