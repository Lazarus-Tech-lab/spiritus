package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** #692: text_mention (ссылка на пользователя) и blockquote в начале строки — без снимков, работает всегда. */
class BotEntitiesParseTest {
    @Test fun blockquoteAtLineStart() {
        val p = TextStyles.parse("> цитата\nобычный")
        assertEquals("цитата\nобычный", p.plain)
        assertEquals(0, p.quotes.single().start)
    }

    @Test fun textMentionIsLink() {
        val p = TextStyles.parse("привет [Иван](spiritus://user/u1)!")
        val l = p.links.single()
        assertEquals("Иван", p.plain.substring(l.start, l.end))
        assertEquals("spiritus://user/u1", l.url)
    }
}
