package ru.spiritus.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #: проверка правописания — чистая логика диапазонов и подсветки. */
class SpellCheckLogicTest {

    @Test
    fun rangesAreClippedToTextLength() {
        val normalized = normalizeSpellRanges(listOf(SpellRange(-3, 100)), 5)
        assertEquals(listOf(SpellRange(0, 5)), normalized)
    }

    @Test
    fun emptyAndInvertedRangesAreDropped() {
        val normalized = normalizeSpellRanges(
            listOf(SpellRange(2, 2), SpellRange(4, 1), SpellRange(-5, -1)),
            10
        )
        assertTrue(normalized.isEmpty())
    }

    @Test
    fun overlappingRangesAreMergedAndSorted() {
        val normalized = normalizeSpellRanges(
            listOf(SpellRange(10, 14), SpellRange(0, 5), SpellRange(4, 8)),
            20
        )
        assertEquals(listOf(SpellRange(0, 8), SpellRange(10, 14)), normalized)
    }

    @Test
    fun touchingRangesAreMergedIntoOneUnderline() {
        // смежные диапазоны (склеенные без пробела) — одно подчёркивание
        val normalized = normalizeSpellRanges(listOf(SpellRange(0, 4), SpellRange(4, 9)), 10)
        assertEquals(listOf(SpellRange(0, 9)), normalized)
    }

    @Test
    fun withSpellErrorsUnderlinesErrorWordsInColor() {
        val styled = AnnotatedString("привет мир")
            .withSpellErrors(listOf(SpellRange(0, 5)), Color.Red)
        assertEquals(1, styled.spanStyles.size)
        val span = styled.spanStyles.first()
        assertEquals(0, span.start)
        assertEquals(5, span.end)
        assertEquals(Color.Red, span.item.color)
        assertEquals(TextDecoration.Underline, span.item.textDecoration)
        // сам текст не меняется
        assertEquals("привет мир", styled.text)
    }

    @Test
    fun withSpellErrorsKeepsTextWhenNoRanges() {
        val text = AnnotatedString("привет")
        assertEquals(text, text.withSpellErrors(emptyList(), Color.Red))
    }
}
