package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.core.RichKind.*

class RichMarkdownTest {
    private fun md(plain: String, vararg s: RichSpan) = RichMarkdown.toMarkdown(plain, s.toList())

    /** Круговое преобразование: что увидел отправитель, то и получатель. */
    private fun roundTrip(plain: String, vararg s: RichSpan) {
        val (p, spans) = RichMarkdown.fromMarkdown(md(plain, *s))
        assertEquals(plain, p)
        assertEquals(s.toSet(), spans.toSet())
    }

    @Test fun plainUnchanged() = assertEquals("hello **world**", md("hello **world**"))
    @Test fun bold() = assertEquals("a **bc** d", md("a bc d", RichSpan(2, 4, BOLD)))
    @Test fun underlineUsesTag() = assertEquals("<u>x</u>", md("x", RichSpan(0, 1, UNDERLINE)))
    @Test fun nestedRoundTrip() = roundTrip("hello world", RichSpan(0, 11, BOLD), RichSpan(6, 11, ITALIC))
    @Test fun overlappingRoundTrip() = roundTrip("abcdef", RichSpan(0, 4, BOLD), RichSpan(2, 6, ITALIC))
    @Test fun leadingSpaceInSpan() {
        val (p, spans) = RichMarkdown.fromMarkdown(md("a  b", RichSpan(1, 4, BOLD)))
        assertEquals("a  b", p)
        assertEquals(listOf(RichSpan(3, 4, BOLD)), spans)
    }
    @Test fun acrossLines() {
        val (p, spans) = RichMarkdown.fromMarkdown(md("ab\ncd", RichSpan(0, 5, BOLD)))
        assertEquals("ab\ncd", p)
        assertEquals(setOf(RichSpan(0, 2, BOLD), RichSpan(3, 5, BOLD)), spans.toSet())
    }
    @Test fun linkRoundTrip() = roundTrip("see site", RichSpan(4, 8, LINK, "https://x.ru"))
    @Test fun codeRoundTrip() = roundTrip("run ls now", RichSpan(4, 6, CODE))
    @Test fun preRoundTrip() = roundTrip("x\nval a = 1\ny", RichSpan(2, 11, PRE))
    @Test fun spoilerAndStrike() = roundTrip("secret old", RichSpan(0, 6, SPOILER), RichSpan(7, 10, STRIKE))
    @Test fun quoteRoundTrip() = roundTrip("hi\nquoted line\nbye", RichSpan(3, 14, QUOTE))
    @Test fun autolinkIsNotStyle() = assertEquals(emptyList<RichSpan>(), RichMarkdown.fromMarkdown("go https://a.ru").second)

    @Test fun toggleApplies() = assertEquals(listOf(RichSpan(1, 3, BOLD)), RichMarkdown.toggle("abcd", emptyList(), 1, 3, BOLD))
    @Test fun toggleRemovesWhenCovered() =
        assertEquals(listOf(RichSpan(0, 1, BOLD), RichSpan(3, 4, BOLD)), RichMarkdown.toggle("abcd", listOf(RichSpan(0, 4, BOLD)), 1, 3, BOLD))
    @Test fun toggleMergesNeighbours() =
        assertEquals(listOf(RichSpan(0, 4, BOLD)), RichMarkdown.toggle("abcd", listOf(RichSpan(0, 2, BOLD)), 1, 4, BOLD))
    @Test fun quoteExpandsToLines() =
        assertEquals(listOf(RichSpan(3, 7, QUOTE)), RichMarkdown.toggle("ab\ncdef\ngh", emptyList(), 4, 5, QUOTE))
    @Test fun escapesTypedMarkers() {
        for (t in listOf("a **b** c", "x ||y|| z", "`k`", "[a](b)", "<u>q</u>", "> q", "***", "a\\*b", "C:\\dir", "a*b_c"))
            assertEquals(t, RichMarkdown.fromMarkdown(RichMarkdown.toMarkdown(t, emptyList())).first)
        assertEquals("\\*\\*a\\*\\*", RichMarkdown.toMarkdown("**a**", emptyList()))
        assertEquals("a*b", RichMarkdown.toMarkdown("a*b", emptyList()))
    }
    @Test fun clearAll() =
        assertEquals(emptyList<RichSpan>(), RichMarkdown.remove(listOf(RichSpan(0, 2, BOLD), RichSpan(0, 2, ITALIC)), 0, 2, null))
}
