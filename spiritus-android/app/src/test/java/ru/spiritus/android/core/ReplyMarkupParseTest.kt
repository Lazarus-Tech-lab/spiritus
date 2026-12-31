package ru.spiritus.android.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyMarkupParseTest {
    private fun parse(s: String) = parseInlineKeyboard(Json.parseToJsonElement(s))

    @Test fun rowsAndButtons() {
        val r = parse("""{"inline_keyboard":[[{"text":"A","callback_data":"a"},{"text":"B","url":"https://x.y"}],[{"text":"C","copy_text":{"text":"zz"}}]]}""")
        assertEquals(2, r.size)
        assertEquals(BotButton.Callback("A", "a"), r[0][0])
        assertEquals(BotButton.Url("B", "https://x.y"), r[0][1])
        assertEquals(BotButton.Copy("C", "zz"), r[1][0])
    }

    @Test fun switchInlineIsActiveAndUnknownIsInert() {
        val r = parse("""{"inline_keyboard":[[{"text":"S","switch_inline_query":"q"},{"text":"C","switch_inline_query_current_chat":"w"},{"text":"E","switch_inline_query":""},{"text":"U","weird":1}]]}""")
        assertEquals(4, r[0].size)
        assertEquals(BotButton.SwitchInline("S", "q", false), r[0][0])
        assertEquals(BotButton.SwitchInline("C", "w", true), r[0][1])
        assertEquals(BotButton.SwitchInline("E", "", false), r[0][2])
        assertTrue(r[0].take(3).all { it.active })
        assertEquals(BotButton.Inert("U"), r[0][3])
        assertFalse(r[0][3].active)
    }

    @Test fun garbageDoesNotThrow() {
        assertTrue(parseInlineKeyboard(null).isEmpty())
        assertTrue(parseInlineKeyboard(JsonNull).isEmpty())
        assertTrue(parseInlineKeyboard(JsonPrimitive("x")).isEmpty())
        assertTrue(parse("""{"keyboard":[[{"text":"x"}]]}""").isEmpty())
        assertTrue(parse("""{"inline_keyboard":"zzz"}""").isEmpty())
        assertTrue(parse("""{"inline_keyboard":[1,"a",null,[],[5,{"callback_data":"x"}]]}""").isEmpty())
    }

    @Test fun emptyRowsDropped() {
        val r = parse("""{"inline_keyboard":[[],[{"text":"A","callback_data":"a"}],[]]}""")
        assertEquals(1, r.size)
        assertFalse(r[0][0] is BotButton.Inert)
    }
}
