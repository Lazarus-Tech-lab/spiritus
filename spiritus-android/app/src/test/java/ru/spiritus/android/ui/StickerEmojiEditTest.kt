package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerEmojiEditTest {
    @Test fun keepsRestWhenFirstEdited() {
        assertEquals(listOf("😎", "🙂", "🔥"), replaceFirstEmoji(listOf("😀", "🙂", "🔥"), "😎"))
    }

    @Test fun unchangedFirstKeepsAll() {
        val old = listOf("😀", "🙂")
        assertEquals(old, replaceFirstEmoji(old, "😀"))
    }

    @Test fun emptyDropsFirstOnly() {
        assertEquals(listOf("🙂"), replaceFirstEmoji(listOf("😀", "🙂"), " "))
    }

    @Test fun addsToEmptyAndDedups() {
        assertEquals(listOf("😀"), replaceFirstEmoji(emptyList(), "😀"))
        assertEquals(listOf("🙂"), replaceFirstEmoji(listOf("😀", "🙂"), "🙂"))
    }

    @Test fun detectsAnimatedWebp() {
        fun head(flags: Int) = ByteArray(30).also {
            "RIFF".toByteArray().copyInto(it, 0); "WEBP".toByteArray().copyInto(it, 8); "VP8X".toByteArray().copyInto(it, 12)
            it[20] = flags.toByte()
        }
        assertTrue(isAnimatedWebp(head(0x12)))
        assertFalse(isAnimatedWebp(head(0x10)))
        assertFalse(isAnimatedWebp(ByteArray(4)))
    }
}
