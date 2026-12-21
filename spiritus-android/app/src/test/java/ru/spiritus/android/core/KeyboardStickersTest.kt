package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardStickersTest {
    private fun png(w: Int, h: Int, colorType: Int): ByteArray {
        val b = ByteArray(33)
        byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A).copyInto(b)
        fun be(o: Int, v: Int) { b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte(); b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte() }
        be(16, w); be(20, h); b[24] = 8; b[25] = colorType.toByte()
        return b
    }

    private fun webpVp8x(w: Int, h: Int): ByteArray {
        val b = ByteArray(30)
        "RIFF".toByteArray().copyInto(b, 0); "WEBP".toByteArray().copyInto(b, 8); "VP8X".toByteArray().copyInto(b, 12)
        b[20] = 0x10
        fun le24(o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v ushr 8).toByte(); b[o + 2] = (v ushr 16).toByte() }
        le24(24, w - 1); le24(27, h - 1)
        return b
    }

    @Test fun pngWithAlphaIsSticker() = assertTrue(KeyboardStickers.looksLikeSticker(png(512, 512, 6)))
    @Test fun opaquePngIsNot() = assertFalse(KeyboardStickers.looksLikeSticker(png(512, 512, 2)))
    @Test fun hugePngIsNot() = assertFalse(KeyboardStickers.looksLikeSticker(png(1080, 2400, 6)))

    @Test fun webpVp8xParsed() {
        val info = KeyboardStickers.probe(webpVp8x(512, 300))!!
        assertEquals(512, info.width); assertEquals(300, info.height)
        assertTrue(KeyboardStickers.looksLikeSticker(webpVp8x(512, 300)))
    }

    @Test fun jpegAndGifAreNot() {
        assertNull(KeyboardStickers.probe(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(40)))
        assertFalse(KeyboardStickers.looksLikeSticker("GIF89a".toByteArray() + ByteArray(40)))
    }

    @Test fun hashStable() = assertEquals(KeyboardStickers.sha256Hex(byteArrayOf(1, 2)), KeyboardStickers.sha256Hex(byteArrayOf(1, 2)))
}
