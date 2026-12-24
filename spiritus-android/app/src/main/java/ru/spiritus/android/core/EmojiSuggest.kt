package ru.spiritus.android.core

/** #461: подсказки эмодзи над полем ввода — чистая логика (триггер, ранжирование, автозамена) без Android. */
enum class TriggerKind { WORD, EMOTICON, COLON }

/** Слово перед курсором: [start]..курсор — диапазон замены, [query] — что искать (без `:` у COLON). */
data class EmojiTrigger(val start: Int, val word: String, val kind: TriggerKind, val end: Int) {
    val query: String get() = if (kind == TriggerKind.COLON) word.trim(':') else word
}

/** Свой смайлик (пак EMOJI, #319/#457) в виде, не зависящем от DTO. [emojis] — основной первым. */
data class CustomCandidate(
    val packId: String,
    val stickerId: String,
    val name: String,
    val emojis: List<String>,
    val keywords: List<String>,
) {
    val primary: String get() = emojis.firstOrNull().orEmpty()
}

sealed class EmojiSuggestion {
    data class Standard(val emoji: String) : EmojiSuggestion()
    data class Custom(val item: CustomCandidate) : EmojiSuggestion()
}

object EmojiSuggest {
    private val colonWord = Regex("^:[\\p{L}\\p{N}_+-]{2,}:?$")
    private val plainWord = Regex("^[\\p{L}\\p{N}_-]{2,}$")
    private val colonName = Regex("^:([a-z0-9_+-]+):$")

    /** Слово перед курсором: до пробела. `@…` — упоминания (#25), не наше. */
    fun triggerBeforeCursor(text: String, cursor: Int): EmojiTrigger? {
        if (cursor <= 0 || cursor > text.length) return null
        var s = cursor
        while (s > 0 && !text[s - 1].isWhitespace()) s--
        val word = text.substring(s, cursor)
        if (word.isEmpty() || word.startsWith("@")) return null
        val kind = when {
            EmojiSearch.Emoticons.containsKey(word) || EmojiSearch.Emoticons.containsKey(word.lowercase()) -> TriggerKind.EMOTICON
            colonWord.matches(word) -> TriggerKind.COLON
            plainWord.matches(word) -> TriggerKind.WORD
            else -> return null
        }
        return EmojiTrigger(s, word, kind, cursor)
    }

    private fun startsAtWord(text: String, q: String) =
        text.startsWith(q) || text.contains(" $q") || text.contains("-$q") || text.contains("_$q")

    /**
     * Порядок: свои (имя/слово/основной эмодзи) → стандартные (недавние → точные → остальные) →
     * свои с совпавшим только дополнительным эмодзи. Одинаковые имена в разных паках — все варианты.
     */
    fun rank(
        dict: List<EmojiEntry>,
        trigger: EmojiTrigger,
        recents: List<String> = emptyList(),
        customs: List<CustomCandidate> = emptyList(),
        limit: Int = 30,
    ): List<EmojiSuggestion> {
        val q = EmojiSearch.norm(trigger.query)
        if (q.isEmpty()) return emptyList()
        val found = EmojiSearch.search(dict, trigger.query)
        val foundKeys = found.map { EmojiMatch.searchKey(it.emoji) }.toSet()

        val isExact = { e: EmojiEntry ->
            trigger.kind == TriggerKind.EMOTICON || e.nameNorm == q || e.shortNorm == q || q in e.kwNorm
        }
        val recentIdx = recents.withIndex().associate { EmojiMatch.searchKey(it.value) to it.index }
        val recentPart = found.filter { EmojiMatch.searchKey(it.emoji) in recentIdx }
            .sortedBy { recentIdx[EmojiMatch.searchKey(it.emoji)] }
        val rest = found.filter { EmojiMatch.searchKey(it.emoji) !in recentIdx }
        val standard = (recentPart + rest.filter(isExact) + rest.filterNot(isExact)).map { EmojiSuggestion.Standard(it.emoji) }

        val main = ArrayList<EmojiSuggestion>()
        val extra = ArrayList<EmojiSuggestion>()
        for (c in customs) {
            val byText = trigger.kind != TriggerKind.EMOTICON && (
                EmojiSearch.norm(c.name).let { it == q || startsAtWord(it, q) } ||
                    c.keywords.any { EmojiSearch.norm(it).let { k -> k == q || startsAtWord(k, q) } })
            val keys = c.emojis.map { EmojiMatch.searchKey(it) }
            when {
                byText || (keys.isNotEmpty() && keys[0] in foundKeys) -> main += EmojiSuggestion.Custom(c)
                keys.drop(1).any { it in foundKeys } -> extra += EmojiSuggestion.Custom(c)
            }
        }
        // точное совпадение имени — выше внутри своих (стабильно)
        val mainSorted = main.sortedBy { (it as EmojiSuggestion.Custom).item.let { c -> if (EmojiSearch.norm(c.name) == q) 0 else 1 } }
        return (mainSorted + standard + extra).take(limit)
    }

    /**
     * Автозамена: диапазоны токенов, ставших эмодзи — точная текстовка или `:short_name:`.
     * [onlyEndingAt] — только токен, заканчивающийся на этой позиции (пробел после слова); null — все (отправка).
     */
    fun autoReplaceRanges(text: String, dict: List<EmojiEntry>, onlyEndingAt: Int? = null): List<Triple<Int, Int, String>> {
        val out = ArrayList<Triple<Int, Int, String>>()
        var i = 0
        val byShort by lazy(LazyThreadSafetyMode.NONE) { dict.associateBy { it.shortName.lowercase() } }
        while (i < text.length) {
            if (text[i].isWhitespace()) { i++; continue }
            var j = i
            while (j < text.length && !text[j].isWhitespace()) j++
            if (onlyEndingAt == null || j == onlyEndingAt) {
                val tok = text.substring(i, j)
                val emo = EmojiSearch.Emoticons[tok]?.firstOrNull()
                    ?: colonName.matchEntire(tok.lowercase())?.let { byShort[it.groupValues[1]]?.emoji }
                if (emo != null) out += Triple(i, j, emo)
            }
            i = j
        }
        return out
    }

    /**
     * #498: автозамена только когда пользователь ввёл пробел (вставка ровно одного пробела перед курсором).
     * Backspace, смена курсора, вставка/замена фрагмента — не триггер: стёртая замена не возвращается.
     */
    fun isSpaceTyped(prev: String, cur: String, cursor: Int): Boolean {
        if (cur.length != prev.length + 1 || cursor < 1 || cursor > cur.length || cur[cursor - 1] != ' ') return false
        return cur.removeRange(cursor - 1, cursor) == prev
    }
}
