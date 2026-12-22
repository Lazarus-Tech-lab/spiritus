package ru.spiritus.android.ui

import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount

/*
 * Реакции на сообщения (#9): у пользователя одна реакция на сообщение — выбор другой заменяет прежнюю, тап по своей снимает.
 */

/** Быстрые реакции в меню сообщения; первая — та, что ставится двойным тапом. */
val QUICK_REACTIONS = listOf("👍", "❤️", "🔥", "🥰", "👏", "😁", "😂", "😮", "😢", "👎", "🎉", "🤩", "🤔", "🤯")

/** Недавние [recents] первыми, затем остальные из [base] без дублей. */
fun sortedQuickReactions(recents: List<String>, base: List<String> = QUICK_REACTIONS): List<String> {
    val rec = recents.filter { it in base }.distinct()
    return rec + base.filter { it !in recents }
}

/** Что сделать по выбору [emoji]: null — снять мою реакцию, иначе поставить. */
fun MessageResponse.reactionAfterPick(emoji: String): String? =
    if (myReaction == emoji) null else emoji

/**
 * Оптимистичное применение реакции к сообщению — чтобы чип отозвался сразу, до ответа сервера.
 * [emoji] null — снять мою реакцию.
 */
fun MessageResponse.withMyReaction(emoji: String?): MessageResponse {
    val old = myReaction
    if (old == emoji) return this
    var list = reactions
    if (old != null) {
        list = list.mapNotNull { r ->
            if (r.emoji != old) r else if (r.count <= 1) null else r.copy(count = r.count - 1, mine = false)
        }
    }
    if (emoji != null) {
        list = if (list.any { it.emoji == emoji }) {
            list.map { if (it.emoji == emoji) it.copy(count = it.count + 1, mine = true) else it }
        } else {
            list + ReactionCount(emoji, 1, true)
        }
    }
    return copy(reactions = list)
}

/**
 * #261: полный набор реакций (раскрывается в меню сообщения свайпом вниз или ⌄). Быстрый ряд —
 * выбранные в настройках ([DEFAULT_QUICK_REACTIONS] по умолчанию), недавние первыми (#77).
 */
val ALL_REACTIONS = listOf(
    "❤️", "👍", "👎", "🔥", "🥰", "👏", "😁", "🤔", "🤯", "😢", "🎉", "🤩", "😂", "😮",
    "😍", "🙏", "👌", "🤝", "💯", "⚡", "🏆", "💔", "🤨", "😐", "😴", "🤮", "🥱", "😇",
    "🤗", "🫡", "🤪", "😎", "🥳", "😭", "😡", "🙈", "👀", "🤷", "✍️", "💋", "🍾", "🎂",
    "☕", "🌚", "💩", "🤡", "👻", "😈", "🎄", "🆒",
)

/** Быстрый ряд по умолчанию — как в макете #253 (§2.3). */
val DEFAULT_QUICK_REACTIONS = listOf("❤️", "👍", "👎", "🔥", "🥰", "👏", "😁")

/** Быстрый ряд: выбранные пользователем (или по умолчанию), недавние из выбранных — первыми. */
fun quickReactions(chosen: List<String>, recents: List<String>): List<String> {
    val base = chosen.filter { it in ALL_REACTIONS }.ifEmpty { DEFAULT_QUICK_REACTIONS }
    return sortedQuickReactions(recents, base)
}
