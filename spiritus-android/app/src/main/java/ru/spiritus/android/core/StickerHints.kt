package ru.spiritus.android.core

/** Кандидат подсказки стикера: [installed] — пак установлен у пользователя (иначе публичный неустановленный). */
data class HintSticker(val packId: String, val stickerId: String, val emojis: List<String>, val installed: Boolean)

/** #462: подсказки стикеров по одному слову или одному эмодзи во всём поле (как в Telegram). */
object StickerHints {
    /** Сколько эмодзи берём по слову словаря. */
    const val MAX_WORD_EMOJIS = 6

    /** Поле — ровно одно слово (буквы/цифры/дефис/апостроф, без пробелов внутри и знаков); пробелы по краям не в счёт. */
    fun singleWord(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 32) return null
        if (!t.all { it.isLetterOrDigit() || it == '-' || it == '\'' }) return null
        if (!t.any { it.isLetter() }) return null
        return t
    }

    /** Ключ запроса: одно слово или один эмодзи; иначе null (два слова, слово со знаками и т. п.). */
    fun query(text: String): String? = EmojiMatch.singleEmoji(text) ?: singleWord(text)

    /** Эмодзи запроса: одиночный эмодзи — он сам; слово — эмодзи словаря по названию и ключевым словам. */
    fun emojisFor(text: String, dict: List<EmojiEntry>): List<String> {
        EmojiMatch.singleEmoji(text)?.let { return listOf(it) }
        val w = singleWord(text) ?: return emptyList()
        return EmojiSearch.search(dict, w, MAX_WORD_EMOJIS).map { it.emoji }
    }

    /**
     * Порядок: недавние → избранные → установленные → публичные неустановленные; внутри группы — порядок [candidates].
     * Совпадение — по ключу поиска эмодзи (без тона и вариаций). [mineOnly] убирает неустановленные.
     */
    fun select(
        candidates: List<HintSticker>,
        queryEmojis: List<String>,
        recents: List<String>,
        favorites: List<String>,
        mineOnly: Boolean,
        limit: Int = 60,
    ): List<HintSticker> {
        val keys = queryEmojis.map(EmojiMatch::searchKey).toSet()
        if (keys.isEmpty()) return emptyList()
        val matched = candidates.filter { c ->
            (c.installed || !mineOnly) && c.emojis.any { e -> EmojiMatch.split(e).any { EmojiMatch.searchKey(it) in keys } }
        }.distinctBy { it.packId to it.stickerId }
        fun rank(c: HintSticker): Int {
            val id = "${c.packId}:${c.stickerId}"
            val r = recents.indexOf(id)
            if (r >= 0) return r
            val f = favorites.indexOf(id)
            return when {
                f >= 0 -> 10_000 + f
                c.installed -> 20_000
                else -> 30_000
            }
        }
        return matched.sortedBy(::rank).take(limit) // sortedBy стабилен — порядок внутри группы сохраняется
    }
}
