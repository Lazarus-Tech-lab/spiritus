package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSplitTest {
    @Test fun shortTextIsSinglePart() = assertEquals(listOf("привет"), splitMessage(" привет "))

    @Test fun blankIsEmpty() = assertTrue(splitMessage("   \n ").isEmpty())

    @Test fun splitsByWordsAndKeepsAllText() {
        val text = (1..2000).joinToString(" ") { "слово$it" }
        val parts = splitMessage(text, 100)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 100 })
        assertEquals(text.replace(Regex("\\s+"), ""), parts.joinToString("").replace(Regex("\\s+"), ""))
    }

    @Test fun prefersParagraphBoundary() {
        val a = "a".repeat(60)
        val b = "b".repeat(60)
        val parts = splitMessage("$a\n\n$b", 100)
        assertEquals(listOf(a, b), parts)
    }

    @Test fun hardSplitWithoutSeparators() {
        val parts = splitMessage("x".repeat(250), 100)
        assertEquals(listOf(100, 100, 50), parts.map { it.length })
    }

    @Test fun doesNotBreakSurrogatePairs() {
        val text = "😀".repeat(200) // 400 UTF-16 units
        val parts = splitMessage(text, 101)
        assertTrue(parts.all { it.length % 2 == 0 })
        assertEquals(text, parts.joinToString(""))
    }
}
