package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiMatchTest {
    @Test fun singleEmojiRecognized() {
        assertEquals("😀", EmojiMatch.singleEmoji("😀"))
        assertEquals("😀", EmojiMatch.singleEmoji(" 😀 "))
    }

    @Test fun variationSelectorIsNormalized() {
        assertEquals("❤", EmojiMatch.singleEmoji("❤️"))
        assertEquals(EmojiMatch.singleEmoji("❤"), EmojiMatch.singleEmoji("❤️"))
    }

    @Test fun skinToneAndZwjAreOneEmoji() {
        assertEquals("👍🏽", EmojiMatch.singleEmoji("👍🏽"))
        assertEquals("👨‍👩‍👧", EmojiMatch.singleEmoji("👨‍👩‍👧"))
    }

    @Test fun flagIsOneEmoji() {
        assertEquals("🇷🇺", EmojiMatch.singleEmoji("🇷🇺"))
    }

    @Test fun twoEmojisOrTextAreNot() {
        assertNull(EmojiMatch.singleEmoji("😀😀"))
        assertNull(EmojiMatch.singleEmoji("hi 😀"))
        assertNull(EmojiMatch.singleEmoji("привет"))
        assertNull(EmojiMatch.singleEmoji(""))
    }
}
