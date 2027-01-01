package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.core.ParsedText
import ru.spiritus.android.core.StyleKind
import ru.spiritus.android.core.StyleSpan
import ru.spiritus.android.core.TextStyles

/**
 * #148 (A19): разметка стилей текста сообщений — парсер и strip.
 * Индексы span'ов проверяются по plain-тексту, а не по исходнику.
 */
class TextStylesTest {

    private fun span(p: ParsedText, kind: StyleKind): StyleSpan? = p.spans.firstOrNull { it.kind == kind }

    private fun slice(p: ParsedText, s: StyleSpan): String = p.plain.substring(s.start, s.end)

    @Test
    fun plainTextPassesThrough() {
        val p = TextStyles.parse("привет, как дела?")
        assertEquals("привет, как дела?", p.plain)
        assertTrue(p.spans.isEmpty())
        assertTrue(p.quotes.isEmpty())
    }

    @Test
    fun boldItalicStrikethroughUnderline() {
        val p = TextStyles.parse("**жирный** и __курсив__ и ~~зачёркнутый~~ и <u>подчёркнутый</u>")
        assertEquals("жирный и курсив и зачёркнутый и подчёркнутый", p.plain)
        assertEquals("жирный", slice(p, span(p, StyleKind.BOLD)!!))
        assertEquals("курсив", slice(p, span(p, StyleKind.ITALIC)!!))
        assertEquals("зачёркнутый", slice(p, span(p, StyleKind.STRIKE)!!))
        assertEquals("подчёркнутый", slice(p, span(p, StyleKind.UNDERLINE)!!))
    }

    @Test
    fun nestedStylesKeepOuterRange() {
        val p = TextStyles.parse("**жирный __и курсив__ конец**")
        assertEquals("жирный и курсив конец", p.plain)
        val bold = span(p, StyleKind.BOLD)!!
        val italic = span(p, StyleKind.ITALIC)!!
        assertEquals("жирный и курсив конец", slice(p, bold))
        assertEquals("и курсив", slice(p, italic))
        assertTrue(bold.start < italic.start && italic.end <= bold.end)
    }

    @Test
    fun unclosedMarkerEndsAtLineEnd() {
        val p = TextStyles.parse("до **жирный\nпосле обычный")
        assertEquals("до жирный\nпосле обычный", p.plain)
        val bold = span(p, StyleKind.BOLD)!!
        // Жирным остаётся только хвост первой строки — маркер не «съедает» остаток текста.
        assertEquals("жирный", slice(p, bold))
    }

    @Test
    fun strayMarkersStayLiteral() {
        val p = TextStyles.parse("цена ** 100 и 2 * 3")
        assertEquals("цена ** 100 и 2 * 3", p.plain)
        assertTrue(p.spans.isEmpty())
    }

    @Test
    fun inlineCodeIsNotParsedInside() {
        val p = TextStyles.parse("смотри `**не жирный**` тут")
        assertEquals("смотри **не жирный** тут", p.plain)
        val code = span(p, StyleKind.CODE)!!
        assertEquals("**не жирный**", slice(p, code))
        assertTrue(p.spans.none { it.kind == StyleKind.BOLD })
    }

    @Test
    fun codeBlockDropsLanguageTag() {
        val p = TextStyles.parse("```kotlin\nval x = 1\n```")
        assertEquals("val x = 1", p.plain)
        assertEquals("val x = 1", slice(p, span(p, StyleKind.PRE)!!))
    }

    @Test
    fun spoilerIsSpanned() {
        val p = TextStyles.parse("обычный ||спойлер|| снова")
        assertEquals("обычный спойлер снова", p.plain)
        val spoiler = span(p, StyleKind.SPOILER)!!
        assertEquals("спойлер", slice(p, spoiler))
        assertEquals(1, p.spoilers.size)
    }

    @Test
    fun linkWithLabelAndUrl() {
        val p = TextStyles.parse("документация: [сайт](https://example.ru/a)")
        assertEquals("документация: сайт", p.plain)
        val link = span(p, StyleKind.LINK)!!
        assertEquals("сайт", slice(p, link))
        assertEquals("https://example.ru/a", link.url)
    }

    @Test
    fun bareUrlBecomesLinkKeepingText() {
        val p = TextStyles.parse("смотри https://example.ru/page, ок")
        assertEquals("смотри https://example.ru/page, ок", p.plain)
        val link = span(p, StyleKind.LINK)!!
        assertEquals("https://example.ru/page", slice(p, link))
        assertEquals("https://example.ru/page", link.url)
    }

    @Test
    fun quoteLinesGroupIntoBlocks() {
        val p = TextStyles.parse("> первая\n> вторая\nобычный\n> третья")
        assertEquals("первая\nвторая\nобычный\nтретья", p.plain)
        assertEquals(2, p.quotes.size)
        assertEquals("первая\nвторая\n", p.plain.substring(p.quotes[0].start, p.quotes[0].end))
        assertEquals("третья", p.plain.substring(p.quotes[1].start, p.quotes[1].end))
    }

    @Test
    fun quoteAloneWithoutSpace() {
        val p = TextStyles.parse(">цитата")
        assertEquals("цитата", p.plain)
        assertEquals(1, p.quotes.size)
    }

    @Test
    fun gtInsideLineIsLiteral() {
        val p = TextStyles.parse("5 > 3 и 6 > 4")
        assertEquals("5 > 3 и 6 > 4", p.plain)
        assertTrue(p.quotes.isEmpty())
    }

    @Test
    fun stripRemovesAllMarkup() {
        assertEquals(
            "жирный код спойлер ссылка",
            TextStyles.strip("**жирный** `код` ||спойлер|| [ссылка](https://x.ru)")
        )
        assertEquals("цитата\nтекст", TextStyles.strip("> цитата\nтекст"))
        assertEquals("", TextStyles.strip("```kotlin\n```"))
    }

    @Test
    fun crlfIsNormalized() {
        val p = TextStyles.parse("> цитата\r\nтекст")
        assertEquals("цитата\nтекст", p.plain)
        assertEquals(1, p.quotes.size)
    }
}

class TextStylesMarkdownTest {
    private fun kinds(src: String) = ru.spiritus.android.core.TextStyles.parse(src).spans.map { it.kind }

    @org.junit.Test fun dashUnderline() {
        val p = ru.spiritus.android.core.TextStyles.parse("a --подчёркнуто-- b")
        org.junit.Assert.assertEquals("a подчёркнуто b", p.plain)
        org.junit.Assert.assertEquals(listOf(ru.spiritus.android.core.StyleKind.UNDERLINE), p.spans.map { it.kind })
    }

    @org.junit.Test fun dashesInPlainTextStayLiteral() {
        org.junit.Assert.assertEquals("a -- b", ru.spiritus.android.core.TextStyles.strip("a -- b"))
        org.junit.Assert.assertEquals("---", ru.spiritus.android.core.TextStyles.strip("---"))
        org.junit.Assert.assertEquals("a--b", ru.spiritus.android.core.TextStyles.strip("a--b"))
        org.junit.Assert.assertEquals("-->", ru.spiritus.android.core.TextStyles.strip("-->"))
    }

    @org.junit.Test fun escapesKeepMarkersAsText() {
        org.junit.Assert.assertEquals("**не жирный**", ru.spiritus.android.core.TextStyles.strip("\\**не жирный\\**"))
        org.junit.Assert.assertEquals("a_b", ru.spiritus.android.core.TextStyles.strip("a\\_b"))
        org.junit.Assert.assertEquals("> не цитата", ru.spiritus.android.core.TextStyles.strip("\\> не цитата"))
    }

    @org.junit.Test fun backslashBeforeOrdinaryCharStaysLiteral() {
        org.junit.Assert.assertEquals("a--b", ru.spiritus.android.core.TextStyles.strip("a\\-\\-b"))
        org.junit.Assert.assertEquals("a\\*b", ru.spiritus.android.core.TextStyles.strip("`a\\*b`"))
        org.junit.Assert.assertEquals("C:\\dir\\file", ru.spiritus.android.core.TextStyles.strip("C:\\dir\\file"))
    }

    @org.junit.Test fun codeBlockKeepsDeclaredLanguage() {
        val p = ru.spiritus.android.core.TextStyles.parse("```python\nprint(1)\n```")
        val pre = p.spans.single { it.kind == ru.spiritus.android.core.StyleKind.PRE }
        org.junit.Assert.assertEquals("python", pre.lang)
        org.junit.Assert.assertEquals("print(1)", p.plain)
    }

    @org.junit.Test fun codeBlockWithoutLanguage() {
        val p = ru.spiritus.android.core.TextStyles.parse("```\nx = 1\n```")
        org.junit.Assert.assertNull(p.spans.single().lang)
    }

    @org.junit.Test fun clearFormattingRemovesMarkers() {
        val patch = ru.spiritus.android.core.TextFormatOps.clear("**bold** and __it__", 0, 19)!!
        org.junit.Assert.assertEquals("bold and it", patch.text)
        org.junit.Assert.assertNull(ru.spiritus.android.core.TextFormatOps.clear("plain", 0, 5))
    }
}
