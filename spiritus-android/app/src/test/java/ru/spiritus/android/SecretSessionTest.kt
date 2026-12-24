package ru.spiritus.android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretKeyStore
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.data.MessageResponse

/** #58: ключ SECRET-сессии не должен портиться собственным hello. */
class SecretSessionTest {

    /** #492: fake-хранилище с ключами по (serverId, accountId, …);accountId null — старый формат. */
    private class InMemorySecretKeyStore : SecretKeyStore {
        private val identity = mutableMapOf<Triple<String, String?, String>, String>()
        private val peers = mutableMapOf<Triple<String, String?, String>, String>()
        private val helloSent = mutableSetOf<Triple<String, String?, String>>()
        private val verified = mutableMapOf<Triple<String, String?, String>, String>()
        private val changed = mutableSetOf<Triple<String, String?, String>>()

        override fun secretIdentityPriv(serverId: String, accountId: String?): String? =
            identity[Triple(serverId, accountId, "id")]
        override fun saveSecretIdentityPriv(serverId: String, accountId: String?, b64: String?) {
            val k = Triple(serverId, accountId, "id")
            if (b64 == null) identity.remove(k) else identity[k] = b64
        }
        override fun secretPeerPub(serverId: String, accountId: String?, chatId: String): String? =
            peers[Triple(serverId, accountId, chatId)]
        override fun saveSecretPeerPub(serverId: String, accountId: String?, chatId: String, b64: String) {
            peers[Triple(serverId, accountId, chatId)] = b64
        }
        override fun secretHelloSent(serverId: String, accountId: String?, chatId: String): Boolean =
            Triple(serverId, accountId, chatId) in helloSent
        override fun markSecretHelloSent(serverId: String, accountId: String?, chatId: String) {
            helloSent += Triple(serverId, accountId, chatId)
        }
        override fun secretKeyVerified(serverId: String, accountId: String?, chatId: String): String? =
            verified[Triple(serverId, accountId, chatId)]
        override fun saveSecretKeyVerified(serverId: String, accountId: String?, chatId: String, hex: String?) {
            val k = Triple(serverId, accountId, chatId)
            if (hex == null) verified.remove(k) else verified[k] = hex
        }
        override fun secretKeyChanged(serverId: String, accountId: String?, chatId: String): Boolean =
            Triple(serverId, accountId, chatId) in changed
        override fun saveSecretKeyChanged(serverId: String, accountId: String?, chatId: String, changed: Boolean) {
            val k = Triple(serverId, accountId, chatId)
            if (changed) this.changed += k else this.changed -= k
        }
    }

    private fun hello(session: SecretSession, chatId: String = CHAT) = MessageResponse(
        id = "hello",
        chatId = chatId,
        senderId = "someone",
        createdAt = "2026-12-16T12:00:00Z",
        nonce = session.helloNonce()
    )

    @Test
    fun ownHelloIsNotLearnedAsPeerKey() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        assertFalse(a.learnFromMessage(CHAT, hello(a)))
        assertNull(a.peerPublic(CHAT))
        assertNull(a.sessionKey(CHAT))
    }

    @Test
    fun ownHelloDoesNotOverwriteLearnedPeerKey() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        val b = SecretSession(InMemorySecretKeyStore(), "srv")
        // История: сначала hello собеседника, затем свой.
        a.learnFromMessages(CHAT, listOf(hello(b), hello(a)))
        assertArrayEquals(b.identityPublic(), a.peerPublic(CHAT))
    }

    @Test
    fun helloExchangeDerivesTheSameKey() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        val b = SecretSession(InMemorySecretKeyStore(), "srv")
        assertTrue(b.learnFromMessage(CHAT, hello(a)))
        assertTrue(a.learnFromMessage(CHAT, hello(b)))
        val ka = a.sessionKey(CHAT)
        val kb = b.sessionKey(CHAT)
        assertNotNull(ka)
        assertNotNull(kb)
        assertArrayEquals(ka, kb)
        val enc = SecretCrypto.encryptText(ka!!, "привет")
        assertEquals("привет", SecretCrypto.decryptText(kb!!, enc.nonce, enc.bodyBase64))
    }

    @Test
    fun storedOwnKeyIsIgnoredAndRepairedByRealHello() {
        val store = InMemorySecretKeyStore()
        val a = SecretSession(store, "srv")
        // Как после старого бага: свой hello сохранён ключом собеседника.
        store.saveSecretPeerPub("srv", null, CHAT, SecretCrypto.b64(a.identityPublic()))
        assertNull(a.peerPublic(CHAT))
        assertNull(a.sessionKey(CHAT))
        val b = SecretSession(InMemorySecretKeyStore(), "srv")
        assertTrue(a.learnFromMessage(CHAT, hello(b)))
        assertArrayEquals(b.identityPublic(), a.peerPublic(CHAT))
    }

    @Test
    fun nonHelloNonceIsIgnored() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        val enc = SecretCrypto.encryptText(ByteArray(32), "x")
        val msg = MessageResponse(id = "m", chatId = CHAT, senderId = "u", createdAt = "0", nonce = enc.nonce)
        assertFalse(a.learnFromMessage(CHAT, msg))
        assertNull(a.peerPublic(CHAT))
    }

    @Test
    fun fingerprintIsSameForBothSidesAndVerifyIsLocal() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        val b = SecretSession(InMemorySecretKeyStore(), "srv")
        assertNull(a.fingerprint(CHAT))
        a.learnFromMessage(CHAT, hello(b)); b.learnFromMessage(CHAT, hello(a))
        assertEquals(a.fingerprint(CHAT), b.fingerprint(CHAT))
        assertFalse(a.isVerified(CHAT))
        a.setVerified(CHAT, true)
        assertTrue(a.isVerified(CHAT))
        assertFalse(b.isVerified(CHAT))
        a.setVerified(CHAT, false)
        assertFalse(a.isVerified(CHAT))
    }

    @Test
    fun peerKeyChangeFlagsWarningAndDropsVerified() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        val b = SecretSession(InMemorySecretKeyStore(), "srv")
        val b2 = SecretSession(InMemorySecretKeyStore(), "srv")
        a.learnFromMessage(CHAT, hello(b))
        assertFalse(a.keyChanged(CHAT)) // первое знакомство — не смена
        a.setVerified(CHAT, true)
        assertTrue(a.learnFromMessage(CHAT, hello(b2)))
        assertTrue(a.keyChanged(CHAT))
        assertFalse(a.isVerified(CHAT))
        a.setVerified(CHAT, true)
        assertFalse(a.keyChanged(CHAT))
    }

    @Test
    fun repeatedHistoryWithTwoPeerHellosDoesNotRaiseFlag() {
        val a = SecretSession(InMemorySecretKeyStore(), "srv")
        val b = SecretSession(InMemorySecretKeyStore(), "srv")
        val b2 = SecretSession(InMemorySecretKeyStore(), "srv")
        val history = listOf(hello(b), hello(b2), hello(a))
        a.learnFromMessages(CHAT, history)
        assertFalse(a.keyChanged(CHAT))
        a.setVerified(CHAT, true)
        repeat(3) { a.learnFromMessages(CHAT, history) }
        assertFalse(a.keyChanged(CHAT))
        assertTrue(a.isVerified(CHAT))
        assertArrayEquals(b2.identityPublic(), a.peerPublic(CHAT))
    }

    private companion object {
        const val CHAT = "chat-1"
    }
}
