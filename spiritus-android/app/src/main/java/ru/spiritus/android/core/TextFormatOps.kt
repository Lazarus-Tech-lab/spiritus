package ru.spiritus.android.core

/**
 * #148 (A19): вставка стилей в поле ввода — чистая логика без Compose.
 * Возвращает патч для `TextFieldState.edit { replace(...) }`: диапазон, новый текст
 * и куда встать выделение/курсор после вставки маркеров.
 */
data class TextPatch(
    val start: Int,
    val end: Int,
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

object TextFormatOps {

    /** Обернуть выделение маркерами разметки; null — выделения нет (нечего форматировать). */
    fun wrap(text: String, start: Int, end: Int, open: String, close: String): TextPatch? {
        val (s, e) = normalize(text, start, end) ?: return null
        return TextPatch(
            start = s,
            end = e,
            text = open + text.substring(s, e) + close,
            // Выделение остаётся на содержимом — маркеры не попадают под него.
            selectionStart = s + open.length,
            selectionEnd = e + open.length
        )
    }

    /** Гиперссылка: `[выделение](url)`. */
    fun link(text: String, start: Int, end: Int, url: String): TextPatch? =
        wrap(text, start, end, "[", "]($url)")

    /** Каждую строку выделения пометить как цитату (`> …`). */
    fun prefixLines(text: String, start: Int, end: Int, prefix: String): TextPatch? {
        val (s, e) = normalize(text, start, end) ?: return null
        val selected = text.substring(s, e)
        val rebuilt = selected.lineSequence()
            .joinToString("\n") { line -> if (line.isEmpty()) line else prefix + line }
        if (rebuilt == selected) return null
        return TextPatch(
            start = s,
            end = e,
            text = rebuilt,
            selectionStart = s,
            selectionEnd = s + rebuilt.length
        )
    }

    /**
     * «Очистить форматирование» (#159): убирает маркеры разметки внутри выделения
     * (жирный, курсив, ссылки, цитаты и т.д.), оставляя текст. null — нечего очищать.
     */
    fun clear(text: String, start: Int, end: Int): TextPatch? {
        val (s, e) = normalize(text, start, end) ?: return null
        val selected = text.substring(s, e)
        val cleaned = TextStyles.strip(selected)
        if (cleaned == selected) return null
        return TextPatch(
            start = s,
            end = e,
            text = cleaned,
            selectionStart = s,
            selectionEnd = s + cleaned.length
        )
    }

    /** Перевернутое выделение (конец до начала) и пустое — не форматируются. */
    private fun normalize(text: String, start: Int, end: Int): Pair<Int, Int>? {
        val s = start.coerceIn(0, text.length)
        val e = end.coerceIn(0, text.length)
        val from = minOf(s, e)
        val to = maxOf(s, e)
        if (from == to) return null
        return from to to
    }
}
