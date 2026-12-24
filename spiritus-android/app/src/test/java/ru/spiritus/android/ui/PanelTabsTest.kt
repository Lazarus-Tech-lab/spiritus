package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelTabsTest {
    @Test fun migratesPanelTab() {
        assertEquals("emoji", normalizePanelTab("custom"))
        assertEquals("emoji", normalizePanelTab(null))
        assertEquals("emoji", normalizePanelTab("zzz"))
        for (t in PANEL_TABS) assertEquals(t, normalizePanelTab(t))
        assertEquals(listOf("emoji", "gif", "stickers"), PANEL_TABS)
    }

    @Test fun customPacksAfterStandard() {
        assertEquals(listOf("a", "b", "p1", "p2"), emojiSectionOrder(listOf("a", "b"), listOf("p1", "p2")))
    }

    @Test fun customEmojiMatching() {
        assertTrue(customEmojiMatches("", emptyList(), null, emptyList(), null, emptyList()))
        assertTrue(customEmojiMatches("кот", emptyList(), "Котик", emptyList(), null, emptyList()))
        assertTrue(customEmojiMatches("cat", emptyList(), null, listOf("big cat"), null, emptyList()))
        assertTrue(customEmojiMatches("x", listOf("❤️"), null, emptyList(), "❤", emptyList()))
        assertFalse(customEmojiMatches("x", listOf("🐱"), "dog", emptyList(), "❤", emptyList()))
    }
}
