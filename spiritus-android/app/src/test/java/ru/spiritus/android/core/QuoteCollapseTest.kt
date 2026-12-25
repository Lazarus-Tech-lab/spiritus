package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteCollapseTest {
    private fun longQuote(n: Int) = (1..n).joinToString("\n") { "> line$it" }

    @Test fun shortQuoteUntouched() {
        val p = TextStyles.parse(longQuote(3))
        val r = collapseQuotes(p, emptySet(), maxLines = 5)
        assertEquals(p, r.parsed)
        assertTrue(r.longQuotes.isEmpty())
    }

    @Test fun defaultThresholdIsFourLines() {
        assertEquals(4, QUOTE_COLLAPSE_LINES)
        assertTrue(collapseQuotes(TextStyles.parse(longQuote(4)), emptySet()).longQuotes.isEmpty())
        assertTrue(collapseQuotes(TextStyles.parse(longQuote(5)), emptySet()).longQuotes.single().collapsed)
    }

    @Test fun longQuoteIsCollapsedToFirstLines() {
        val p = TextStyles.parse(longQuote(10))
        val r = collapseQuotes(p, emptySet(), maxLines = 3)
        assertEquals("line1\nline2\nline3…", r.parsed.plain)
        assertEquals(1, r.longQuotes.size)
        assertTrue(r.longQuotes[0].collapsed)
    }

    @Test fun expandedQuoteIsKeptButTappable() {
        val p = TextStyles.parse(longQuote(10))
        val key = p.quotes.single().start
        val r = collapseQuotes(p, setOf(key), maxLines = 3)
        assertEquals(p.plain, r.parsed.plain)
        assertEquals(false, r.longQuotes.single().collapsed)
    }

    @Test fun spansAfterQuoteAreShifted() {
        val src = longQuote(10) + "\n\n**tail**"
        val p = TextStyles.parse(src)
        val r = collapseQuotes(p, emptySet(), maxLines = 3)
        val bold = r.parsed.spans.single { it.kind == StyleKind.BOLD }
        assertEquals("tail", r.parsed.plain.substring(bold.start, bold.end))
    }

    @Test fun quoteRangeCoversCollapsedText() {
        val p = TextStyles.parse(longQuote(10))
        val r = collapseQuotes(p, emptySet(), maxLines = 3)
        val q = r.parsed.quotes.single()
        assertEquals(0, q.start)
        assertEquals(r.parsed.plain.length, q.end)
    }
}
