package ru.spiritus.android.core

/** Предел длины quoteText на сервере (#160). */
const val MAX_QUOTE_CHARS = 1024

/**
 * #160: где подсветить цитату в оригинале. [plain] — полный (не свёрнутый) plain-текст оригинала.
 * Сначала смещение с сохранённым текстом; если текст правили — первый indexOf; иначе null
 * (вызывающий подсвечивает весь пузырь).
 */
object QuoteHighlight {
    fun find(plain: String, quoteText: String?, quoteOffset: Int?): IntRange? {
        val q = quoteText?.trim().orEmpty()
        if (q.isEmpty()) return null
        if (quoteOffset != null && quoteOffset >= 0 && quoteOffset + q.length <= plain.length &&
            plain.regionMatches(quoteOffset, q, 0, q.length)
        ) return quoteOffset until quoteOffset + q.length
        val i = plain.indexOf(q)
        return if (i >= 0) i until i + q.length else null
    }
}
