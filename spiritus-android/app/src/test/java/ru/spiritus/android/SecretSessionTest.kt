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

    private class InMemorySecretKeyStore : SecretKeyStore {
        private val identity = mutableMapOf<String, String>()
        private val peers = mutableMapOf<Pair<String, String>, String>()
        private val helloSent = mutableSetOf<Pair<String, String>>()

        override fun secretIdentityPriv(serverId: String): String? = identity[serverId]
        override fun saveSecretIdentityPriv(serverId: String, b64: String?) {
            if (b64 == null) identity.remove(serverId) else identity[serverId] = b64
        }
        override fun secretPeerPub(serverId: String, chatId: String): String? = peers[serverId to chatId]
        override fun saveSecretPeerPub(serverId: String, chatId: String, b64: String) {
            peers[serverId to chatId] = b64
        }
        override fun secretHelloSent(serverId: String, chatId: String): Boolean =
            (serverId to chatId) in helloSent
        override fun markSecretHelloSent(serverId: String, chatId: String) {
            helloSent += serverId to chatId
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
        store.saveSecretPeerPub("srv", CHAT, SecretCrypto.b64(a.identityPublic()))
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

    private companion object {
        const val CHAT = "chat-1"
    }
}
