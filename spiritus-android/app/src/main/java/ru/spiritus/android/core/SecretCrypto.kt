package ru.spiritus.android.core

import ru.spiritus.android.data.MessageResponse
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Minimal E2EE for SECRET pair chats (server stores ciphertext for 24h).
 *
 * Protocol (v1, no server key directory exists in the API):
 *  - each device holds an X25519 identity keypair (private part encrypted in
 *    the local secure store, generated on first use);
 *  - opening a secret chat sends a "hello" message whose nonce is
 *    "v1.hello.<base64 identity public key>" — the peer learns the public key
 *    from it and replies with its own hello;
 *  - message key = HKDF-SHA256(X25519(myPriv, peerPub), salt = chatId);
 *  - messages: nonce = "v1.msg.<base64 iv>", body = base64(AES-256-GCM ct);
 *  - files: iv (12 bytes) || AES-GCM ciphertext, encrypted before upload.
 * Identity public keys travel in the nonce field (visible to the server as
 * metadata) — this is a v1 trade-off until a prekey directory exists.
 */
object X25519 {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val BASE = BigInteger.valueOf(9)

    private fun clamp(k: ByteArray): ByteArray {
        val b = k.copyOf()
        b[0] = (b[0].toInt() and 248).toByte()
        b[31] = ((b[31].toInt() and 127) or 64).toByte()
        return b
    }

    private fun decodeLE(bytes: ByteArray): BigInteger {
        val rev = bytes.reversedArray()
        val v = BigInteger(1, rev)
        // mask the top bit (RFC 7748 decodeUCoordinate)
        return v.and(BigInteger.ONE.shiftLeft(255).subtract(BigInteger.ONE))
    }

    private fun encodeLE(value: BigInteger): ByteArray {
        val out = ByteArray(32)
        var v = value.mod(P)
        for (i in 0 until 32) {
            out[i] = v.and(BigInteger.valueOf(0xFF)).toInt().toByte()
            v = v.shiftRight(8)
        }
        return out
    }

    fun generatePrivate(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(32).also { random.nextBytes(it) }

    fun publicKey(privateKey: ByteArray): ByteArray =
        ladder(privateKey, encodeLE(BASE))

    fun sharedSecret(privateKey: ByteArray, publicKey: ByteArray): ByteArray? {
        if (publicKey.size != 32) return null
        val result = ladder(privateKey, publicKey)
        if (result.all { it.toInt() == 0 }) return null // contributory-behaviour check
        return result
    }

    private fun ladder(scalarBytes: ByteArray, uBytes: ByteArray): ByteArray {
        val k = clamp(scalarBytes)
        val x1 = decodeLE(uBytes)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0
        val a24p2 = A24 + BigInteger.valueOf(2)
        for (t in 254 downTo 0) {
            val bit = ((k[t / 8].toInt() ushr (t % 8)) and 1)
            swap = swap xor bit
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = bit
            val a = (x2 + z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = (x2 - z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = (aa - bb).mod(P)
            val c = (x3 + z3).mod(P)
            val d = (x3 - z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            x3 = (da + cb).mod(P).let { it.multiply(it).mod(P) }
            z3 = x1.multiply((da - cb).mod(P).let { it.multiply(it).mod(P) }).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }
        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }
        val result = x2.multiply(z2.modInverse(P)).mod(P)
        return encodeLE(result)
    }
}

object SecretCrypto {
    private val random = SecureRandom()

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        fun hmac(key: ByteArray, data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(if (key.isEmpty()) ByteArray(32) else key, "HmacSHA256"))
            return mac.doFinal(data)
        }
        val prk = hmac(salt, ikm)
        val out = mutableListOf<Byte>()
        var t = ByteArray(0)
        var counter = 1
        while (out.size < length) {
            t = hmac(prk, t + info + byteArrayOf(counter.toByte()))
            out.addAll(t.toList())
            counter++
        }
        return out.take(length).toByteArray()
    }

    fun sessionKey(shared: ByteArray, chatId: String): ByteArray =
        hkdf(shared, chatId.toByteArray(Charsets.UTF_8), "spiritus-secret-v1".toByteArray(Charsets.UTF_8), 32)

    private fun cipherKey(key: ByteArray) = SecretKeySpec(key, "AES")

    data class EncryptedText(val bodyBase64: String, val nonce: String)

    fun encryptText(key: ByteArray, plaintext: String): EncryptedText {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, cipherKey(key), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedText(
            bodyBase64 = Base64.getEncoder().encodeToString(ct),
            nonce = "v1.msg." + Base64.getEncoder().encodeToString(iv)
        )
    }

    fun decryptText(key: ByteArray, nonce: String?, bodyBase64: String?): String? {
        if (nonce == null || bodyBase64.isNullOrBlank()) return null
        val parts = nonce.split(".")
        if (parts.size != 3 || parts[0] != "v1" || parts[1] != "msg") return null
        return runCatching {
            val iv = Base64.getDecoder().decode(parts[2])
            val ct = Base64.getDecoder().decode(bodyBase64)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, cipherKey(key), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    /** File format: iv(12) || AES-GCM ciphertext. */
    fun encryptFile(key: ByteArray, plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, cipherKey(key), GCMParameterSpec(128, iv))
        return iv + cipher.doFinal(plain)
    }

    fun decryptFile(key: ByteArray, data: ByteArray): ByteArray? {
        if (data.size <= 12) return null
        return runCatching {
            val iv = data.copyOfRange(0, 12)
            val ct = data.copyOfRange(12, data.size)
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, cipherKey(key), GCMParameterSpec(128, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun unb64(text: String): ByteArray? = runCatching { Base64.getDecoder().decode(text) }.getOrNull()
}

/**
 * Хранилище ключевого материала SECRET-чатов: identity-ключ устройства,
 * публичные ключи собеседников и отметки «hello отправлен».
 * На Android реализация — [SessionStore] (SharedPreferences + Keystore).
 * #492: ключи — по паре (serverId, accountId); accountId null — старый формат (миграция).
 */
interface SecretKeyStore {
    fun secretIdentityPriv(serverId: String, accountId: String? = null): String?
    fun saveSecretIdentityPriv(serverId: String, accountId: String?, b64: String?)
    fun secretPeerPub(serverId: String, accountId: String?, chatId: String): String?
    fun saveSecretPeerPub(serverId: String, accountId: String?, chatId: String, b64: String)
    fun secretHelloSent(serverId: String, accountId: String?, chatId: String): Boolean
    fun markSecretHelloSent(serverId: String, accountId: String?, chatId: String)

    /** #29: hex-отпечаток, который пользователь подтвердил («Ключ проверен»). */
    fun secretKeyVerified(serverId: String, accountId: String?, chatId: String): String?
    fun saveSecretKeyVerified(serverId: String, accountId: String?, chatId: String, hex: String?)

    /** #29: ключ собеседника сменился после того, как он уже был известен. */
    fun secretKeyChanged(serverId: String, accountId: String?, chatId: String): Boolean
    fun saveSecretKeyChanged(serverId: String, accountId: String?, chatId: String, changed: Boolean)
}

/**
 * Per-account secret-chat state: identity keypair + peer public keys,
 * persisted (encrypted) in [SecretKeyStore] keyed by server and account (#492).
 */
class SecretSession(
    private val sessions: SecretKeyStore,
    private val serverId: String,
    private val accountId: String? = null
) {
    private var cachedPriv: ByteArray? = null

    fun identityPrivate(): ByteArray {
        cachedPriv?.let { return it }
        val stored = sessions.secretIdentityPriv(serverId, accountId)
        val priv = stored?.let { SecretCrypto.unb64(it) } ?: X25519.generatePrivate()
        if (stored == null) {
            sessions.saveSecretIdentityPriv(serverId, accountId, SecretCrypto.b64(priv))
        }
        cachedPriv = priv
        return priv
    }

    fun identityPublic(): ByteArray = X25519.publicKey(identityPrivate())

    fun peerPublic(chatId: String): ByteArray? {
        val stored = sessions.secretPeerPub(serverId, accountId, chatId)?.let { SecretCrypto.unb64(it) }
            ?: return null
        // #58: из-за старого бага (свой hello заучивался как hello собеседника)
        // в хранилище мог лежать наш собственный публичный ключ. Он не может
        // быть ключом собеседника и даёт нерасшифровываемую сессию — игнорируем.
        if (stored.contentEquals(identityPublic())) return null
        return stored
    }

    /** Learn the peer identity public key from a hello nonce. Returns true if learned now. */
    fun learnFromMessage(chatId: String, message: MessageResponse): Boolean {
        val nonce = message.nonce ?: return false
        if (!nonce.startsWith("v1.hello.")) return false
        val pubB64 = nonce.removePrefix("v1.hello.")
        val pub = SecretCrypto.unb64(pubB64) ?: return false
        if (pub.size != 32) return false
        // #58: свой hello несёт наш же ключ; заучив его как ключ собеседника,
        // получаем сессию DH(свой priv, свой pub), которая не расшифровывает
        // чужие сообщения, пока настоящий hello не перезапишет значение.
        if (pub.contentEquals(identityPublic())) return false
        val existing = peerPublic(chatId)
        if (existing != null && existing.contentEquals(pub)) return false
        if (existing != null) sessions.saveSecretKeyChanged(serverId, accountId, chatId, true)
        sessions.saveSecretPeerPub(serverId, accountId, chatId, pubB64)
        return true
    }

    /** #29: отпечаток общего ключа чата; null, пока собеседник не прислал hello. */
    fun fingerprint(chatId: String): KeyFingerprint.Result? {
        val peer = peerPublic(chatId) ?: return null
        return KeyFingerprint.compute(identityPublic(), peer)
    }

    /** Ключ проверен, если подтверждённый отпечаток совпадает с текущим. */
    fun isVerified(chatId: String): Boolean {
        val fp = fingerprint(chatId) ?: return false
        return sessions.secretKeyVerified(serverId, accountId, chatId) == fp.hex
    }

    fun setVerified(chatId: String, verified: Boolean) {
        if (verified) {
            val fp = fingerprint(chatId) ?: return
            sessions.saveSecretKeyVerified(serverId, accountId, chatId, fp.hex)
            sessions.saveSecretKeyChanged(serverId, accountId, chatId, false)
        } else {
            sessions.saveSecretKeyVerified(serverId, accountId, chatId, null)
        }
    }

    /** Ключ собеседника менялся и новый ещё не подтверждён. */
    fun keyChanged(chatId: String): Boolean = sessions.secretKeyChanged(serverId, accountId, chatId)
    fun learnFromMessages(chatId: String, messages: List<MessageResponse>) {
        // #29: история хронологична; берём только последний hello собеседника, иначе при двух
        // его hello (переустановка) ключ «переключался» бы на каждом проходе и плашка возвращалась.
        val own = SecretCrypto.b64(identityPublic())
        val last = messages.lastOrNull {
            val n = it.nonce
            n != null && n.startsWith("v1.hello.") && n.removePrefix("v1.hello.") != own
        } ?: return
        learnFromMessage(chatId, last)
    }

    fun sessionKey(chatId: String): ByteArray? {
        val peer = peerPublic(chatId) ?: return null
        val shared = X25519.sharedSecret(identityPrivate(), peer) ?: return null
        return SecretCrypto.sessionKey(shared, chatId)
    }

    fun selfKey(chatId: String): ByteArray {
        val shared = X25519.sharedSecret(identityPrivate(), identityPublic())
            ?: ByteArray(32)
        return SecretCrypto.sessionKey(shared, chatId)
    }

    fun helloNonce(): String = "v1.hello." + SecretCrypto.b64(identityPublic())

    fun isHelloSent(chatId: String): Boolean = sessions.secretHelloSent(serverId, accountId, chatId)

    fun markHelloSent(chatId: String) = sessions.markSecretHelloSent(serverId, accountId, chatId)
}
