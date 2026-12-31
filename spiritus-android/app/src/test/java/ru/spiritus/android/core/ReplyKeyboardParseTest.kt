package ru.spiritus.android.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #708: разбор reply-клавиатуры, выбор активной разметки, порядок «Назад». */
class ReplyKeyboardParseTest {
    private fun j(s: String): JsonElement = Json.parseToJsonElement(s)

    private data class Msg(val bot: Boolean, val deleted: Boolean, val markup: JsonElement?)
    private fun active(vararg m: Msg) = activeReplyMarkup(m.toList(), { it.bot }, { it.deleted }, { it.markup })

    @Test fun stringsAndObjects() {
        val r = parseReplyKeyboard(j("""{"keyboard":[["A",{"text":"B"}],[{"text":" "}],[],"x",[1,null,"C"]],"resize_keyboard":true,"one_time_keyboard":true,"input_field_placeholder":"Выбери"}""")) as ReplyKeyboard
        assertEquals(listOf(listOf("A", "B"), listOf("C")), r.rows)
        assertEquals(true, r.resize); assertEquals(true, r.oneTime); assertEquals("Выбери", r.placeholder)
    }

    @Test fun garbage() {
        assertNull(parseReplyKeyboard(null))
        assertNull(parseReplyKeyboard(j("[]")))
        assertNull(parseReplyKeyboard(j("""{"keyboard":[[],[""]]}""")))
        assertNull(parseReplyKeyboard(j("""{"keyboard":"x"}""")))
        assertNull(parseReplyKeyboard(j("""{"inline_keyboard":[[{"text":"a","callback_data":"b"}]]}""")))
    }

    @Test fun removeAndForce() {
        assertEquals(RemoveKeyboard, parseReplyKeyboard(j("""{"remove_keyboard":true}""")))
        assertNull(parseReplyKeyboard(j("""{"remove_keyboard":false}""")))
        assertEquals(ForceReply("Ответ"), parseReplyKeyboard(j("""{"force_reply":true,"input_field_placeholder":"Ответ"}""")))
    }

    @Test fun activeSelection() {
        val kb1 = j("""{"keyboard":[["A"]]}""")
        val kb2 = j("""{"keyboard":[["B"]]}""")
        val rm = j("""{"remove_keyboard":true}""")
        assertEquals(1, active(Msg(true, false, kb1), Msg(true, false, kb2), Msg(true, false, null))?.index)
        // удалённое и не-бот пропускаются
        assertEquals(0, active(Msg(true, false, kb1), Msg(true, true, kb2), Msg(false, false, kb2))?.index)
        // remove скрывает; бот после remove снова показывает
        assertNull(active(Msg(true, false, kb1), Msg(true, false, rm)))
        assertEquals(2, active(Msg(true, false, kb1), Msg(true, false, rm), Msg(true, false, kb2))?.index)
        assertEquals(ForceReply(""), active(Msg(true, false, kb1), Msg(true, false, j("""{"force_reply":true}""")))?.markup)
        assertNull(active())
    }

    @Test fun backOrder() {
        fun n(bot: Boolean = false, panel: Boolean = false, st: Boolean = false, sug: Boolean = false) =
            ChatBack.next(false, false, false, panel, st, sug, false, bot)
        assertEquals(BackStep.BOT_KEYBOARD, n(bot = true))
        assertEquals(BackStep.STICKER_PANEL, n(bot = true, st = true))
        assertEquals(BackStep.EMOJI_SUGGEST, n(bot = true, sug = true))
        assertEquals(BackStep.PANEL, n(panel = true))
        assertEquals(BackStep.VIDEO, ChatBack.next(true, false, false, false, false, false, false, true))
    }
}
