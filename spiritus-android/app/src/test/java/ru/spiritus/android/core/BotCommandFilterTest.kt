package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.BotCommandResponse

class BotCommandFilterTest {
    private val a = BotCommandResponse("1", "spiritus", "start", "Старт")
    private val b = BotCommandResponse("2", "other_bot", "status", null)
    private val c = BotCommandResponse("1", "spiritus", "help", null)

    @Test fun prefix() {
        assertEquals("", commandPrefix("/"))
        assertEquals("st", commandPrefix("/st"))
        assertEquals("st", commandPrefix("/st@bot"))
        assertNull(commandPrefix("hi /st"))
        assertNull(commandPrefix("/start x"))
    }

    @Test fun filter() {
        val all = listOf(a, b, c)
        assertEquals(listOf(a, b, c), filterBotCommands(all, ""))
        assertEquals(listOf(a, b), filterBotCommands(all, "ST"))
        assertEquals(listOf(c), filterBotCommands(all, "he"))
        assertEquals(emptyList<BotCommandResponse>(), filterBotCommands(all, "zz"))
    }

    @Test fun insert() {
        assertEquals("/start ", commandInsertText(a, false))
        assertEquals("/start@spiritus ", commandInsertText(a, true))
        assertEquals("/x ", commandInsertText(BotCommandResponse("1", null, "/x"), true))
    }
}
