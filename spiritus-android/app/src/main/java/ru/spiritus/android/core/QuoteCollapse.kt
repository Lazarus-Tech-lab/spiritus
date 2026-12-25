package ru.spiritus.android.core

/** Длинная цитата в отображаемом тексте: [start, end) — по новому plain, [key] — её позиция в исходном. */
data class LongQuote(val start: Int, val end: Int, val key: Int, val collapsed: Boolean)

/** Порог сворачивания цитаты: строк больше этого числа — сворачиваем (#160). */
const val QUOTE_COLLAPSE_LINES = 4

data class CollapseResult(val parsed: ParsedText, val longQuotes: List<LongQuote>)

/**
 * #160: длинные цитаты (строк больше [maxLines]) сворачиваются: остаются первые [maxLines] строк
 * и «…»; раскрытие — по тапу (ключ раскрытой цитаты — её начало в исходном plain, [expanded]).
 * Индексы всех span'ов и цитат пересчитываются под сокращённый текст.
 */
fun collapseQuotes(parsed: ParsedText, expanded: Set<Int>, maxLines: Int = QUOTE_COLLAPSE_LINES): CollapseResult {
    if (parsed.quotes.isEmpty()) return CollapseResult(parsed, emptyList())
    data class Cut(val from: Int, val to: Int) // [from, to) заменяется на «…»
    val cuts = mutableListOf<Cut>()
    val longKeys = mutableListOf<Pair<QuoteRange, Boolean>>() // quote → collapsed
    for (q in parsed.quotes) {
        val body = parsed.plain.substring(q.start, q.end).trimEnd('\n')
        val lines = body.split('\n')
        if (lines.size <= maxLines) continue
        if (q.start in expanded) {
            longKeys += q to false
            continue
        }
        var keepEnd = q.start
        for (i in 0 until maxLines) keepEnd += lines[i].length + (if (i < maxLines - 1) 1 else 0)
        val cutTo = q.start + body.length
        cuts += Cut(keepEnd, cutTo)
        longKeys += q to true
    }
    if (longKeys.isEmpty()) return CollapseResult(parsed, emptyList())

    val ell = "…"
    fun map(pos: Int): Int {
        var delta = 0
        for (c in cuts) {
            when {
                pos <= c.from -> return pos + delta
                pos < c.to -> return c.from + delta + ell.length
                else -> delta += ell.length - (c.to - c.from)
            }
        }
        return pos + delta
    }
    val sb = StringBuilder()
    var last = 0
    for (c in cuts) {
        sb.append(parsed.plain, last, c.from).append(ell)
        last = c.to
    }
    sb.append(parsed.plain, last, parsed.plain.length)

    val spans = parsed.spans.mapNotNull { s ->
        val ns = map(s.start)
        val ne = map(s.end)
        if (ne > ns) s.copy(start = ns, end = ne) else null
    }
    val quotes = parsed.quotes.map { QuoteRange(map(it.start), map(it.end)) }
    val longs = longKeys.map { (q, collapsed) -> LongQuote(map(q.start), map(q.end), q.start, collapsed) }
    return CollapseResult(ParsedText(sb.toString(), spans, quotes), longs)
}
