package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuoteHighlightTest {
    private val plain = "Привет, мир. Как дела? Привет, мир."

    @Test fun offsetMatches() = assertEquals(23 until 35, QuoteHighlight.find(plain, "Привет, мир.", 23))

    @Test fun staleOffsetFallsBackToIndexOf() = assertEquals(0 until 12, QuoteHighlight.find(plain, "Привет, мир.", 5))

    @Test fun nullOffsetUsesIndexOf() = assertEquals(13 until 22, QuoteHighlight.find(plain, "Как дела?", null))

    @Test fun notFoundGivesNull() = assertNull(QuoteHighlight.find(plain, "нет такого", 3))

    @Test fun blankQuoteGivesNull() = assertNull(QuoteHighlight.find(plain, "  ", 0))
}
