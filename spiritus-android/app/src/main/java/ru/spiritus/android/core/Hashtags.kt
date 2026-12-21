package ru.spiritus.android.core

/** Хэштег в отображаемом тексте: [start, end) включает «#»; [tag] — с «#». */
data class HashtagSpan(val start: Int, val end: Int, val tag: String)

/**
 * #157: поиск #тегов в тексте. Тег — «#» + 2..64 букв/цифр/«_», не после буквы/цифры/«_»/«&»
 * (чтобы не ловить якоря и HTML-сущности вроде «&#39;») и не внутри кода/ссылок ([excluded]).
 */
object Hashtags {
    private val re = Regex("""(?<![\p{L}\p{N}_&#])#([\p{L}\p{N}_]{2,64})""")

    fun find(plain: String, excluded: List<IntRange> = emptyList()): List<HashtagSpan> =
        re.findAll(plain).mapNotNull { m ->
            val start = m.range.first
            val end = m.range.last + 1
            if (excluded.any { start in it || (end - 1) in it }) null
            else HashtagSpan(start, end, m.value)
        }.toList()
}
