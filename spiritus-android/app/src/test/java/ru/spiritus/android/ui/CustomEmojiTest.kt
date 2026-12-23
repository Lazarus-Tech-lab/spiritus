package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #319: токен своего смайлика и подсказка по эмодзи в тексте. */
class CustomEmojiTest {
    private val pack = "11111111-2222-3333-4444-555555555555"
    private val st = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"

    @Test fun tokenRoundTrip() {
        val t = CustomEmoji.token("😀", pack, st)
        assertEquals("<:😀:$pack:$st>", t)
        val found = CustomEmoji.find("привет $t!")
        assertEquals(1, found.size)
        assertEquals("😀", found[0].emoji)
        assertEquals(pack, found[0].packId)
        assertEquals(st, found[0].stickerId)
        assertEquals(7, found[0].start)
    }

    @Test fun fallbackReplacesTokensWithEmoji() {
        val text = "ок ${CustomEmoji.token("👍", pack, st)} и ${CustomEmoji.token("🔥", pack, st)}"
        assertEquals("ок 👍 и 🔥", CustomEmoji.fallback(text))
        assertTrue(CustomEmoji.has(text))
        assertFalse(CustomEmoji.has("<:nope:123>"))
    }

    @Test fun emptyEmojiGetsPlaceholder() = assertEquals("<:🙂:$pack:$st>", CustomEmoji.token("", pack, st))

    @Test fun inlineHintOnlyWithOtherText() {
        assertEquals("😀", emojiBeforeCursor("привет 😀", "привет 😀".length))
        assertNull("одиночный эмодзи — подсказки стикеров", emojiBeforeCursor("😀", 2))
        assertNull("курсор не после эмодзи", emojiBeforeCursor("😀 привет", "😀 привет".length))
        assertNull(emojiBeforeCursor("", 0))
    }
}
