package ru.spiritus.android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.X25519

class SecretCryptoTest {

    @Test
    fun dhSymmetry() {
        val aPriv = X25519.generatePrivate()
        val bPriv = X25519.generatePrivate()
        val aPub = X25519.publicKey(aPriv)
        val bPub = X25519.publicKey(bPriv)
        val ab = X25519.sharedSecret(aPriv, bPub)
        val ba = X25519.sharedSecret(bPriv, aPub)
        assertNotNull(ab)
        assertArrayEquals(ab, ba)
    }

    @Test
    fun knownVector() {
        // Cross-checked against Python `cryptography` X25519:
        //   privA = 0102..20, pubB and shared secret as below.
        fun hex(s: String): ByteArray =
            ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val privA = hex("0102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f20")
        val pubB = hex("5714769d116bf76436ae74bc793d2c30ad1903c59ac5273805c7e2698b410c36")
        val expected = hex("c9ea6a3f79a000b60b076d4afc990b272f3f0b5aaa3f0b8713c209273e363863")
        val result = X25519.sharedSecret(privA, pubB)
        assertNotNull(result)
        assertArrayEquals(expected, result)
    }

    @Test
    fun textRoundTrip() {
        val key = SecretCrypto.sessionKey(ByteArray(32) { it.toByte() }, "chat-1")
        val encrypted = SecretCrypto.encryptText(key, "привет, секрет! 🔒")
        assertEquals("привет, секрет! 🔒", SecretCrypto.decryptText(key, encrypted.nonce, encrypted.bodyBase64))
        val otherKey = SecretCrypto.sessionKey(ByteArray(32) { (it * 7).toByte() }, "chat-1")
        assertNull(SecretCrypto.decryptText(otherKey, encrypted.nonce, encrypted.bodyBase64))
    }

    @Test
    fun fileRoundTrip() {
        val key = ByteArray(32) { 42 }
        val plain = ByteArray(1000) { (it % 251).toByte() }
        val encrypted = SecretCrypto.encryptFile(key, plain)
        assertArrayEquals(plain, SecretCrypto.decryptFile(key, encrypted))
        assertNull(SecretCrypto.decryptFile(ByteArray(32) { 1 }, encrypted))
    }
}
