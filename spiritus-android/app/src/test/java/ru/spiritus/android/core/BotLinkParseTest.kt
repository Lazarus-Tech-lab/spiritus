package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotLinkParseTest {
    private val srv = "https://h:7788/"

    @Test fun custom() {
        assertEquals(BotLink("spiritus", null), parseBotLink("spiritus://bot/spiritus"))
        assertEquals(BotLink("my_bot", "abc"), parseBotLink("spiritus://bot/my_bot?start=abc"))
    }

    @Test fun ownServer() {
        assertEquals(BotLink("my_bot", "p 1"), parseBotLink("https://h:7788/bot/my_bot?start=p%201", srv))
        assertNull(parseBotLink("https://h:7788/bot/my_bot", null))
    }

    @Test fun foreignAndGarbage() {
        assertNull(parseBotLink("https://evil.com/bot/my_bot", srv))
        assertNull(parseBotLink("spiritus://join/abcdefgh12"))
        assertNull(parseBotLink("spiritus://bot/"))
        assertNull(parseBotLink("spiritus://bot/a b"))
        assertNull(parseBotLink(null))
    }

    @Test fun longStartDropped() {
        assertEquals(BotLink("my_bot", null), parseBotLink("spiritus://bot/my_bot?start=" + "a".repeat(65)))
    }
}
