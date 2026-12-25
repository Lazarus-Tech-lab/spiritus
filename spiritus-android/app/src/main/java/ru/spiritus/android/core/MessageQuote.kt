package ru.spiritus.android.core

/**
 * #160: цитата текста для поля ввода: каждая строка с префиксом «> », не длиннее [maxChars].
 * Вложенных цитат нет: ведущие «>» в строках исходного текста убираются.
 */
object MessageQuote {
    private val leadingQuote = Regex("^\\s*(>\\s?)+")

    fun build(text: String, maxChars: Int = 400): String {
        val t = text.trim()
        if (t.isEmpty()) return ""
        val cut = if (t.length > maxChars) t.take(maxChars).trimEnd() + "…" else t
        return cut.lines().joinToString("\n") { "> " + it.replace(leadingQuote, "") } + "\n"
    }
}
