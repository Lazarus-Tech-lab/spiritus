package ru.spiritus.android.ui


import org.junit.Assert.assertEquals
import org.junit.Test

class StickerSectionsTest {
    @Test fun startsAccountForHeaders() = assertEquals(listOf(0, 4, 5), stickerSectionStarts(listOf(3, 0, 10)))

    @Test fun customPackSectionsFollowStandard() {
        // 3 стандартные категории (по 2 эмодзи) + 2 пака: заголовки паков идут после стандартных
        assertEquals(listOf(0, 3, 6, 9, 11), stickerSectionStarts(emojiSectionOrder(listOf(2, 2, 2), listOf(1, 3))))
    }

    @Test fun sectionAtIndex() {
        val starts = stickerSectionStarts(listOf(3, 0, 10))
        assertEquals(0, stickerSectionAt(0, starts))
        assertEquals(0, stickerSectionAt(3, starts))
        assertEquals(1, stickerSectionAt(4, starts))
        assertEquals(2, stickerSectionAt(9, starts))
        assertEquals(-1, stickerSectionAt(0, emptyList()))
    }

    @Test fun headerIndicesMatchStarts() {
        val cells = listOf(true, false, false, true, false, true)
        assertEquals(listOf(0, 3, 5), headerIndices(cells))
        assertEquals(stickerSectionStarts(listOf(2, 1, 0)), headerIndices(cells))
    }

    @Test fun categoryIconIsFirstEmoji() {
        assertEquals("😀", categoryIcon(listOf("😀", "😁")))
        assertEquals("🙂", categoryIcon(emptyList()))
    }
}
