package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerSelectionTest {
    @Test fun startActivatesAndCounts() {
        val s = StickerSelection().start("a")
        assertTrue(s.active); assertEquals(1, s.count); assertTrue(s.isSelected("a"))
    }

    @Test fun toggleAddsAndRemoves() {
        val s = StickerSelection().start("a").toggle("b")
        assertEquals(2, s.count)
        assertEquals(setOf("b"), s.toggle("a").ids)
    }

    @Test fun removingLastExitsMode() {
        val s = StickerSelection().start("a").toggle("a")
        assertFalse(s.active); assertEquals(0, s.count)
    }

    @Test fun toggleIgnoredWhenInactive() {
        assertFalse(StickerSelection().toggle("a").active)
    }

    @Test fun retainDropsMissing() {
        val s = StickerSelection().start("a").toggle("b").retain(listOf("b", "c"))
        assertEquals(setOf("b"), s.ids)
        assertFalse(s.retain(emptyList()).active)
    }
}
