package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.core.KeyFingerprint

class KeyFingerprintTest {
    private val a = ByteArray(32) { it.toByte() }
    private val b = ByteArray(32) { (it * 7 + 3).toByte() }
    private val c = ByteArray(32) { (it * 5 + 1).toByte() }

    @Test
    fun symmetric() = assertEquals(KeyFingerprint.compute(a, b), KeyFingerprint.compute(b, a))

    @Test
    fun differentKeysDifferentFingerprint() =
        assertNotEquals(KeyFingerprint.compute(a, b).hex, KeyFingerprint.compute(a, c).hex)

    @Test
    fun emojiIndexesMatchDigestBits() {
        // Независимая проверка извлечения 6 бит: через строку из двоичных знаков.
        val d = java.security.MessageDigest.getInstance("SHA-256").run { update(a); update(b); digest() }
        val bits = d.joinToString("") { Integer.toBinaryString((it.toInt() and 0xff) or 0x100).substring(1) }
        val expected = (0 until KeyFingerprint.EMOJI_COUNT).map { KeyFingerprint.EMOJI[bits.substring(it * 6, it * 6 + 6).toInt(2)] }
        assertEquals(expected, KeyFingerprint.compute(a, b).emoji)
    }

    @Test
    fun format() {
        val r = KeyFingerprint.compute(a, b)
        assertEquals(KeyFingerprint.EMOJI_COUNT, r.emoji.size)
        assertTrue(r.emoji.all { it in KeyFingerprint.EMOJI })
        assertEquals(8, r.hex.split(" ").size)
        assertEquals(64, KeyFingerprint.EMOJI.toSet().size)
    }
}
