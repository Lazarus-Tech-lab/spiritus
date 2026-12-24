package ru.spiritus.android.ui

import ru.spiritus.android.core.EmojiMatch

/** #459: вкладки панели под полем ввода в порядке показа. */
val PANEL_TABS: List<String> = listOf("emoji", "gif", "stickers")

/** Сохранённая вкладка → допустимая; старое `custom` (убрано в #459) и неизвестное → `emoji`. */
fun normalizePanelTab(saved: String?): String = if (saved != null && saved in PANEL_TABS) saved else "emoji"

/** Порядок секций вкладки «Эмодзи»: сначала стандартные категории, затем секции своих паков. */
fun <T> emojiSectionOrder(standard: List<T>, customPacks: List<T>): List<T> = standard + customPacks

/** Подходит ли свой смайлик запросу: имя, ключевые слова, эмодзи (запрос-словарь уже раскрыт в [queryEmojis]). */
fun customEmojiMatches(
    query: String, queryEmojis: List<String>, name: String?, keywords: List<String>, emoji: String?, emojis: List<String>,
): Boolean {
    if (query.isBlank()) return true
    if (name?.contains(query, ignoreCase = true) == true) return true
    if (keywords.any { it.contains(query, ignoreCase = true) }) return true
    return queryEmojis.any { q -> EmojiMatch.stickerMatches(emoji, q) || emojis.any { EmojiMatch.stickerMatches(it, q) } }
}
