package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiMatchTest {
    @Test fun singleEmojiRecognized() {
        assertEquals("😀", EmojiMatch.singleEmoji("😀"))
        assertEquals("😀", EmojiMatch.singleEmoji(" 😀 "))
    }

    @Test fun twoEmojisAreNotSingle() { // #462: подсказка только по одному эмодзи
        assertNull(EmojiMatch.singleEmoji("😀😀"))
        assertNull(EmojiMatch.singleEmoji("😀 привет"))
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

    // #317: поиск стикера по смайлику.
    @Test fun splitKeepsZwjAndFlags() {
        assertEquals(listOf("😀", "❤️", "👨‍👩‍👧", "🇷🇺"), EmojiMatch.split("😀❤️👨‍👩‍👧🇷🇺"))
        assertEquals(listOf("👍🏽"), EmojiMatch.split("👍🏽"))
        assertEquals(listOf("🔥"), EmojiMatch.split("огонь 🔥"))
    }

    @Test fun matchIgnoresSkinToneAndVariation() {
        org.junit.Assert.assertTrue(EmojiMatch.stickerMatches("👍", "👍🏽"))
        org.junit.Assert.assertTrue(EmojiMatch.stickerMatches("❤️", "❤"))
        org.junit.Assert.assertTrue(EmojiMatch.stickerMatches("😀🔥", "🔥"))
        org.junit.Assert.assertFalse(EmojiMatch.stickerMatches("😀", "🔥"))
        org.junit.Assert.assertFalse(EmojiMatch.stickerMatches(null, "🔥"))
    }
}
