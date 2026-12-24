package ru.spiritus.android.core

/**
 * #458: словарь эмодзи (CLDR ru+en) и поиск по нему — чистая логика без Android.
 * Её используют панель эмодзи (#459) и подсказки при наборе (#461).
 *
 * Asset `emoji_dict.tsv` генерирует `scripts/gen_emoji_dict.py` (формат — в его докстринге):
 * эмодзи ⇥ группа ⇥ short_name ⇥ имя_ru ⇥ ключевые слова ru+en через '|' ⇥ вариант с оттенком 🏻.
 */
data class EmojiEntry(
    val emoji: String,
    val group: Int,
    /** snake_case-название en для `:name:`. */
    val shortName: String,
    val nameRu: String,
    val keywords: List<String>,
    /** Тот же эмодзи со светлым оттенком 🏻 (null — оттенки не поддерживаются). */
    val toneVariant: String?,
) {
    internal val nameNorm: String = EmojiSearch.norm(nameRu)
    internal val shortNorm: String = EmojiSearch.norm(shortName.replace('_', ' '))
    internal val kwNorm: List<String> = keywords.map { EmojiSearch.norm(it) }

    /** Эмодзи с выбранным оттенком (null/пусто — без оттенка). */
    fun withTone(tone: String?): String {
        val v = toneVariant
        if (v == null || tone.isNullOrEmpty()) return emoji
        return v.replace(EmojiSearch.TONES[0], tone)
    }
}

object EmojiSearch {
    val TONES = listOf("🏻", "🏼", "🏽", "🏾", "🏿")

    /** Текстовки → эмодзи (первый — основной). */
    val Emoticons: Map<String, List<String>> = mapOf(
        ":)" to listOf("🙂", "😊"), ":-)" to listOf("🙂", "😊"), "=)" to listOf("🙂", "😊"),
        "(:" to listOf("🙂"), ":(" to listOf("🙁", "😞"), ":-(" to listOf("🙁", "😞"),
        ":D" to listOf("😃", "😄"), ":-D" to listOf("😃", "😄"), "xD" to listOf("😆"), "XD" to listOf("😆"),
        ";)" to listOf("😉"), ";-)" to listOf("😉"), "<3" to listOf("❤️"), "</3" to listOf("💔"),
        ":P" to listOf("😛"), ":p" to listOf("😛"), ":-P" to listOf("😛"), ";P" to listOf("😜"),
        ":O" to listOf("😮"), ":o" to listOf("😮"), ":-O" to listOf("😮"), ":*" to listOf("😘"),
        ":'(" to listOf("😢"), ":/" to listOf("😕"), ":-/" to listOf("😕"), ":|" to listOf("😐"),
        ":-|" to listOf("😐"), "B)" to listOf("😎"), "8)" to listOf("😎"), "O:)" to listOf("😇"),
        ">:(" to listOf("😠"), ":@" to listOf("😠"), "-_-" to listOf("😑"), "^^" to listOf("😊"),
        "^_^" to listOf("😊"), ":3" to listOf("😺"), "(y)" to listOf("👍"), "(n)" to listOf("👎"),
    )

    /** Самые ходовые эмодзи — при равном уровне совпадения идут первыми. */
    private val popularRank: Map<String, Int> = listOf(
        "❤️", "👍", "🔥", "😂", "😊", "🙂", "😍", "😘", "😭", "😢", "🙏", "👏", "🎉", "😉", "😎", "🤔", "👎", "😡", "🥰", "🤣",
    ).withIndex().associate { it.value to it.index }

    /** Нижний регистр, ё→е, лишние пробелы схлопнуты. */
    fun norm(s: String): String = s.trim().lowercase().replace('ё', 'е').replace(spaces, " ")

    private val spaces = Regex("\\s+")

    /** Разбор asset: строки с '#' — комментарии. */
    fun parse(lines: Sequence<String>): List<EmojiEntry> = lines.mapNotNull { line ->
        if (line.isEmpty() || line.startsWith("#")) return@mapNotNull null
        val f = line.split('\t')
        if (f.size < 5) return@mapNotNull null
        EmojiEntry(
            emoji = f[0], group = f[1].toIntOrNull() ?: 0, shortName = f[2], nameRu = f[3],
            keywords = if (f[4].isEmpty()) emptyList() else f[4].split('|'),
            toneVariant = f.getOrNull(5)?.takeIf { it.isNotEmpty() },
        )
    }.toList()

    private fun startsAtWord(text: String, q: String): Boolean =
        text.startsWith(q) || text.contains(" $q") || text.contains("-$q")

    /**
     * Поиск по названию и ключевым словам (ru и en одновременно): по началу слова, регистр и ё/е не важны.
     * Порядок: текстовка → название целиком → ключевое слово целиком → начало названия → начало ключевого слова;
     * внутри уровня — порядок словаря.
     */
    fun search(dict: List<EmojiEntry>, query: String, limit: Int = Int.MAX_VALUE): List<EmojiEntry> {
        val raw = query.trim()
        if (raw.isEmpty()) return emptyList()
        val byEmoji by lazy(LazyThreadSafetyMode.NONE) { dict.associateBy { it.emoji } }
        val head = (Emoticons[raw] ?: Emoticons[raw.lowercase()])?.mapNotNull { byEmoji[it] }.orEmpty()
        val q = norm(raw.trim(':'))
        if (q.isEmpty()) return head.take(limit)
        val tiers = Array(4) { ArrayList<EmojiEntry>() }
        val seen = HashSet<String>().apply { head.forEach { add(it.emoji) } }
        val exact = ArrayList<EmojiEntry>()
        for (e in dict) {
            if (e.emoji in seen) continue
            val tier = when {
                e.nameNorm == q || e.shortNorm == q -> 0
                q in e.kwNorm -> 1
                startsAtWord(e.nameNorm, q) || startsAtWord(e.shortNorm, q) -> 2
                e.kwNorm.any { startsAtWord(it, q) } -> 3
                else -> continue
            }
            tiers[tier].add(e)
        }
        exact.addAll(head)
        // внутри уровня — популярные первыми («сердце» → ❤️), остальные в порядке словаря (sortedBy стабилен)
        return (exact + tiers.flatMap { t -> t.sortedBy { popularRank[it.emoji] ?: Int.MAX_VALUE } }).take(limit)
    }
}
