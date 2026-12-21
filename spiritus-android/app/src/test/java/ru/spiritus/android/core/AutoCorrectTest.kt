package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoCorrectTest {
    @Test fun wordReplacedOnSpace() =
        assertEquals(Correction(0, 5, "helo"), AutoCorrect.detect("helo", "hello ", 4, 4))

    @Test fun midSentence() =
        assertEquals(Correction(4, 9, "wrld"), AutoCorrect.detect("big wrld", "big world ", 8, 8))

    @Test fun cyrillic() =
        assertEquals(Correction(0, 6, "привт"), AutoCorrect.detect("привт", "привет ", 5, 5))

    @Test fun typingIsNot() = assertNull(AutoCorrect.detect("hel", "helo", 3, 3))
    @Test fun deletingIsNot() = assertNull(AutoCorrect.detect("hello", "hell", 5, 5))
    @Test fun completionIsNot() = assertNull(AutoCorrect.detect("hel", "hello ", 3, 3))
    @Test fun pasteOverSelectionIsNot() = assertNull(AutoCorrect.detect("one two", "one three", 4, 7))
    @Test fun farFromCursorIsNot() = assertNull(AutoCorrect.detect("helo world", "hello world", 10, 10))

    @Test fun shiftKeepsAndMoves() {
        val c = listOf(Correction(0, 5, "helo"), Correction(6, 11, "wrld"))
        // вставка перед вторым: «hello big world» — первое на месте, второе сдвинуто
        assertEquals(listOf(Correction(0, 5, "helo"), Correction(10, 15, "wrld")),
            AutoCorrect.shift(c, "hello world", "hello big world"))
    }

    @Test fun shiftDropsEdited() =
        assertEquals(emptyList<Correction>(), AutoCorrect.shift(listOf(Correction(0, 5, "helo")), "hello", "helXlo"))

    @Test fun atCursor() {
        val c = listOf(Correction(0, 5, "helo"))
        assertEquals(c[0], AutoCorrect.at(c, 3))
        assertNull(AutoCorrect.at(c, 7))
    }
}
