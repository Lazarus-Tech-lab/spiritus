package ru.spiritus.android.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #458: поиск по словарю CLDR (реальный asset). */
class EmojiSearchTest {
    private val dict: List<EmojiEntry> = EmojiSearch.parse(
        File("src/main/assets/emoji_dict.tsv").readLines(Charsets.UTF_8).asSequence()
    )

    private fun top(q: String, n: Int = 3) = EmojiSearch.search(dict, q, n).map { it.emoji }

    @Test fun dictionaryIsFull() = assertTrue(dict.size > 1500)

    @Test fun russian() {
        assertTrue("👍" in top("лайк"))
        assertEquals("🔥", top("огонь").first())
        assertTrue("❤️" in top("сердце", 5))
    }

    @Test fun english() {
        assertEquals("🔥", top("fire").first())
        assertTrue("👍" in top("thumbs up"))
    }

    @Test fun emoticons() {
        assertTrue(top(":)").first() in listOf("🙂", "😊"))
        assertEquals("😉", top(";)").first())
        assertEquals("❤️", top("<3").first())
        assertEquals("😛", top(":P").first())
        assertEquals("😮", top(":O").first())
        assertEquals("😃", top(":D").first())
    }

    @Test fun yoEqualsYe() {
        assertEquals(EmojiSearch.search(dict, "ёж", 5), EmojiSearch.search(dict, "еж", 5))
        assertTrue(EmojiSearch.search(dict, "ёж").isNotEmpty())
    }

    @Test fun caseInsensitive() = assertEquals(top("FIRE"), top("fire"))

    @Test fun order() {
        val mk = { e: String, n: String, k: String -> EmojiEntry(e, 0, n, n, k.split('|').filter { it.isNotEmpty() }, null) }
        val d = listOf(
            mk("A", "xxx", "котенок"),      // начало ключевого слова
            mk("B", "котик", ""),           // начало названия
            mk("C", "кот", ""),             // название целиком
            mk("E", "yyy", "кот"),          // ключевое слово целиком
            mk("D", "большой кот", ""),     // начало слова названия
        )
        assertEquals(listOf("C", "E", "B", "D", "A"), EmojiSearch.search(d, "кот").map { it.emoji })
    }

    @Test fun wordStartOnly() = assertTrue(EmojiSearch.search(dict, "ogon").none { it.emoji == "🔥" })

    @Test fun tone() {
        val like = dict.first { it.emoji == "👍" }
        assertEquals("👍", like.withTone(null))
        assertEquals("👍🏽", like.withTone(EmojiSearch.TONES[2]))
    }
}
