package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Test

class StickerSectionsTest {
    @Test fun startsAccountForHeaders() = assertEquals(listOf(0, 4, 5), stickerSectionStarts(listOf(3, 0, 10)))

    @Test fun sectionAtIndex() {
        val starts = stickerSectionStarts(listOf(3, 0, 10))
        assertEquals(0, stickerSectionAt(0, starts))
        assertEquals(0, stickerSectionAt(3, starts))
        assertEquals(1, stickerSectionAt(4, starts))
        assertEquals(2, stickerSectionAt(9, starts))
        assertEquals(-1, stickerSectionAt(0, emptyList()))
    }
}
