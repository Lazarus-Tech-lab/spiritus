package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageQuoteTest {
    @Test fun prefixesEachLine() = assertEquals("> a\n> b\n", MessageQuote.build("a\nb"))
    @Test fun blankGivesEmpty() = assertEquals("", MessageQuote.build("  \n"))
    @Test fun nestedQuoteMarkersAreStripped() = assertEquals("> a\n> b\n> c\n", MessageQuote.build("> a\n>> b\n> > c"))
    @Test fun longTextIsCutWithEllipsis() {
        val q = MessageQuote.build("x".repeat(500), maxChars = 100)
        assertTrue(q.startsWith("> " + "x".repeat(100)))
        assertTrue(q.contains("…"))
    }
}
