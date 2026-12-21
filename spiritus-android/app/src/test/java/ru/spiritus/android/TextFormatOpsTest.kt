package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.core.TextFormatOps

/** #148 (A19): вставка стилей в поле ввода — обёртка выделения маркерами разметки. */
class TextFormatOpsTest {

    @Test
    fun wrapsSelectionKeepingItOnContent() {
        val patch = TextFormatOps.wrap("привет мир", 0, 6, "**", "**")!!
        assertEquals(0, patch.start)
        assertEquals(6, patch.end)
        // text — только замена диапазона, вставляется через replace(start, end, text).
        assertEquals("**привет**", patch.text)
        // Выделение остаётся на слове, а не захватывает звёздочки.
        assertEquals(2, patch.selectionStart)
        assertEquals(8, patch.selectionEnd)
    }

    @Test
    fun wrapsSelectionInTheMiddle() {
        val patch = TextFormatOps.wrap("один два три", 5, 8, "__", "__")!!
        assertEquals(5, patch.start)
        assertEquals(8, patch.end)
        assertEquals("__два__", patch.text)
        assertEquals(7, patch.selectionStart)
        assertEquals(10, patch.selectionEnd)
    }

    @Test
    fun emptySelectionIsNotFormattable() {
        assertNull(TextFormatOps.wrap("текст", 3, 3, "**", "**"))
    }

    @Test
    fun reversedSelectionIsNormalized() {
        val patch = TextFormatOps.wrap("слово", 4, 0, "`", "`")!!
        assertEquals(0, patch.start)
        assertEquals(4, patch.end)
        // Выделены первые 4 буквы: «слов».
        assertEquals("`слов`", patch.text)
    }

    @Test
    fun outOfRangeSelectionIsClamped() {
        val patch = TextFormatOps.wrap("abc", -5, 99, "**", "**")!!
        assertEquals("**abc**", patch.text)
    }

    @Test
    fun linkWrapsSelectionIntoMarkdownLink() {
        val patch = TextFormatOps.link("сайт здесь", 0, 4, "https://x.ru")!!
        assertEquals("[сайт](https://x.ru)", patch.text)
        assertEquals(1, patch.selectionStart)
        assertEquals(5, patch.selectionEnd)
    }

    @Test
    fun quotePrefixesEverySelectedLine() {
        val patch = TextFormatOps.prefixLines("первая\nвторая", 0, 13, "> ")!!
        assertEquals(0, patch.start)
        assertEquals(13, patch.end)
        assertEquals("> первая\n> вторая", patch.text)
        assertEquals(0, patch.selectionStart)
        assertEquals(patch.text.length, patch.selectionEnd)
    }

    @Test
    fun quoteSkipsEmptyLines() {
        val patch = TextFormatOps.prefixLines("а\n\nб", 0, 4, "> ")!!
        assertEquals("> а\n\n> б", patch.text)
    }

    @Test
    fun quoteOnlySelectedFragment() {
        // Выделена только вторая строка — первая не трогается.
        val patch = TextFormatOps.prefixLines("aaa\nbbb", 4, 7, "> ")!!
        assertEquals(4, patch.start)
        assertEquals(7, patch.end)
        assertEquals("> bbb", patch.text)
    }

    @Test
    fun noSelectionForPrefixWhenNothingToDo() {
        assertNull(TextFormatOps.prefixLines("x", 0, 1, ""))
    }
}
