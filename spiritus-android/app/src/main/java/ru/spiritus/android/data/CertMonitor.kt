package ru.spiritus.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.net.ssl.HostnameVerifier
import okhttp3.internal.tls.OkHostnameVerifier
import java.net.URI
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Locale
import java.net.Socket
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Проверка сертификатов с TOFU-пиннингом (trust on first use, как в SSH).
 *
 * - Цепочка доверена системой (обычный CA) → стандартная проверка, включая имя хоста.
 * - Цепочка НЕ доверена (самоподписанный сертификат своего сервера):
 *   - первое подключение к host:port → отпечаток листового сертификата
 *     запоминается («закрепляется»), проблемы показываются в баннере один раз;
 *   - дальше соединение пускается только при совпадении отпечатка,
 *     при несовпадении — обрыв хендшейка (возможна MITM-атака) и проблема
 *     [Problem.PIN_MISMATCH] в UI с кнопкой «Забыть сертификат».
 *
 * Так самоподписанный сертификат владельца сервера продолжает работать,
 * а подмена сертификата посередине — нет.
 */
class CertMonitor(context: Context? = null) {

    enum class Problem {
        SELF_SIGNED, UNTRUSTED, EXPIRED, NOT_YET_VALID, HOSTNAME_MISMATCH, PIN_MISMATCH, OTHER
    }

    data class CertInfo(
        val host: String,
        val port: Int,
        val subject: String,
        val issuer: String,
        val notBeforeEpochMs: Long,
        val notAfterEpochMs: Long,
        val fingerprintSha256: String,
        val problems: Set<Problem>,
        val checkedAtEpochMs: Long = System.currentTimeMillis(),
        /** Сертификат не доверен системой, но совпал с ранее закреплённым отпечатком. */
        val pinned: Boolean = false
    ) {
        val isValid: Boolean get() = problems.isEmpty()
    }

    /** #150: решение по недоверенному системой сертификату (чистая функция — для тестов). */
    enum class Decision { NEEDS_CONFIRMATION, PINNED_OK, PIN_MISMATCH }

    /** #150: сертификат ждёт подтверждения пользователем — соединение до этого не устанавливается. */
    class UnconfirmedCertificateException(val info: CertInfo) :
        CertificateException("Сертификат сервера ${info.host}:${info.port} не подтверждён (${info.fingerprintSha256})")

    private val _pending = MutableStateFlow<CertInfo?>(null)
    /** Первое подключение к серверу с недоверенным сертификатом — показать «Доверять этому серверу?». */
    val pendingConfirmation: StateFlow<CertInfo?> = _pending.asStateFlow()

    /** Пользователь сверил отпечаток и доверяет серверу: закрепляем пин, следующие подключения без вопроса. */
    fun confirmPending(info: CertInfo) {
        savePin(info.host, info.port, info.fingerprintSha256)
        if (_pending.value?.fingerprintSha256 == info.fingerprintSha256) _pending.value = null
    }

    /** Отказ: ничего не закрепляем; при следующей попытке спросим снова. */
    fun dismissPending() {
        _pending.value = null
    }

    private val _infos = MutableStateFlow<Map<String, CertInfo>>(emptyMap())
    val infos: StateFlow<Map<String, CertInfo>> = _infos.asStateFlow()

    // Verdict of the system trust manager for the most recent chain it saw.
    @Volatile private var lastUntrustedFingerprint: String? = null
    @Volatile private var lastTrustError: String? = null
    // Отпечаток, который на этом хендшейке совпал с УЖЕ существовавшим пином.
    @Volatile private var lastPinnedFingerprint: String? = null

    // ---------- хранилище пинов (host:port -> SHA-256 листового сертификата) ----------

    private val pinPrefs: SharedPreferences? =
        context?.applicationContext?.getSharedPreferences("cert_pins", Context.MODE_PRIVATE)
    // Без контекста (юнит-тесты) пины живут в памяти процесса.
    private val memoryPins = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun pinFor(host: String, port: Int): String? =
        pinPrefs?.getString(key(host, port), null) ?: memoryPins[key(host, port)]

    private fun savePin(host: String, port: Int, fingerprint: String) {
        if (pinPrefs != null) pinPrefs.edit().putString(key(host, port), fingerprint).apply()
        else memoryPins[key(host, port)] = fingerprint
    }

    /** «Забыть сертификат»: следующее подключение снова закрепит тот, что пришлёт сервер. */
    fun forgetPin(url: String) {
        val (host, port) = hostPort(url) ?: return
        pinPrefs?.edit()?.remove(key(host, port))?.apply()
        memoryPins.remove(key(host, port))
        synchronized(this) { _infos.value = _infos.value - key(host, port) }
    }

    fun hasPin(url: String): Boolean {
        val (host, port) = hostPort(url) ?: return false
        return pinFor(host, port) != null
    }

    private fun key(host: String, port: Int) =
        "${host.lowercase(Locale.ROOT)}:$port"

    private fun put(info: CertInfo) {
        synchronized(this) {
            _infos.value = _infos.value + (key(info.host, info.port) to info)
        }
    }

    fun infoForUrl(url: String): CertInfo? {
        val (host, port) = hostPort(url) ?: return null
        return _infos.value[key(host, port)]
    }

    fun problemsForUrl(url: String): Set<Problem> =
        infoForUrl(url)?.problems ?: emptySet()

    fun hostPort(url: String): Pair<String, Int>? = try {
        val uri = URI(url)
        val host = uri.host ?: return null
        val port = when {
            uri.port > 0 -> uri.port
            uri.scheme.equals("https", true) -> 443
            else -> 80
        }
        host to port
    } catch (e: Exception) {
        null
    }

    fun isCleartext(url: String): Boolean =
        url.trim().startsWith("http://", ignoreCase = true)

    // ---------- trust manager (системная проверка + TOFU-пиннинг) ----------

    internal fun decide(pin: String?, fingerprint: String): Decision = when {
        pin == null -> Decision.NEEDS_CONFIRMATION
        pin.equals(fingerprint, ignoreCase = true) -> Decision.PINNED_OK
        else -> Decision.PIN_MISMATCH
    }

    private val defaultTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as java.security.KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    /**
     * Решение по цепочке, которую система не приняла. host/port берутся из
     * handshake-сессии (X509ExtendedTrustManager), иначе пиннинг невозможен →
     * соединение отклоняется.
     */
    private fun checkUntrusted(
        chain: Array<out X509Certificate>,
        systemError: CertificateException,
        host: String?,
        port: Int
    ) {
        val leaf = chain.firstOrNull() ?: throw systemError
        val fp = fingerprint(leaf)
        lastUntrustedFingerprint = fp
        lastTrustError = systemError.message
        if (host.isNullOrBlank()) throw systemError
        val effectivePort = if (port > 0) port else 443
        val pin = pinFor(host, effectivePort)
        when (decide(pin, fp)) {
            Decision.NEEDS_CONFIRMATION -> {
                // #150: первое подключение — не закрепляем молча, а спрашиваем пользователя.
                // Хендшейк обрывается; после подтверждения повтор пройдёт по пину.
                lastPinnedFingerprint = null
                val info = certInfo(host, effectivePort, leaf, fp, analyzeProblems(chain.toList()), pinned = false)
                if (_pending.value?.fingerprintSha256 != fp) _pending.value = info
                throw UnconfirmedCertificateException(info)
            }
            Decision.PINNED_OK -> lastPinnedFingerprint = fp
            Decision.PIN_MISMATCH -> {
                lastPinnedFingerprint = null
                val problems = analyzeProblems(chain.toList())
                problems += Problem.PIN_MISMATCH
                put(certInfo(host, effectivePort, leaf, fp, problems, pinned = false))
                throw CertificateException(
                    "Сертификат сервера $host:$effectivePort изменился (ожидался $pin, получен $fp). " +
                        "Возможна подмена соединения."
                )
            }
        }
    }

    val trustManager: X509TrustManager = object : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
            defaultTrustManager.checkClientTrusted(chain, authType)

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) =
            defaultTrustManager.checkClientTrusted(chain, authType)

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) =
            defaultTrustManager.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) =
            check(chain, authType, null, -1)

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) {
            val session = (socket as? SSLSocket)?.handshakeSession
            check(chain, authType, session?.peerHost, session?.peerPort ?: -1)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) =
            check(chain, authType, engine?.peerHost, engine?.peerPort ?: -1)

        private fun check(chain: Array<out X509Certificate>, authType: String, host: String?, port: Int) {
            try {
                defaultTrustManager.checkServerTrusted(chain, authType)
                lastUntrustedFingerprint = null
                lastPinnedFingerprint = null
                lastTrustError = null
            } catch (e: CertificateException) {
                checkUntrusted(chain, e, host, port)
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            defaultTrustManager.acceptedIssuers
    }

    val socketFactory: SSLSocketFactory by lazy {
        val context = javax.net.ssl.SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trustManager), null)
        context.socketFactory
    }

    // ---------- hostname verifier ----------

    /**
     * Имя хоста проверяется строго для сертификатов, доверенных системой.
     * Для самоподписанного сертификата своего сервера (закреплённого TOFU)
     * несовпадение имени допускается: отпечаток — более сильная проверка,
     * а такие сертификаты часто выпущены на localhost/другое имя.
     */
    val hostnameVerifier: HostnameVerifier = HostnameVerifier { hostname, session ->
        val ok = try {
            OkHostnameVerifier.verify(hostname, session)
        } catch (e: SSLPeerUnverifiedException) {
            false
        }
        val leafFp = runCatching {
            (session.peerCertificates.firstOrNull() as? X509Certificate)?.let { fingerprint(it) }
        }.getOrNull()
        // Цепочка не доверена системой, но совпадает с закреплённым для этого host:port.
        val peerPort = runCatching { session.peerPort }.getOrDefault(-1).let { if (it > 0) it else 443 }
        val viaPin = leafFp != null && pinFor(hostname, peerPort).equals(leafFp, ignoreCase = true)
        recordFromSession(hostname, session, hostnameMatches = ok)
        ok || viaPin
    }

    private fun recordFromSession(hostname: String, session: SSLSession, hostnameMatches: Boolean) {
        val certs: List<X509Certificate> = try {
            @Suppress("UNCHECKED_CAST")
            (session.peerCertificates?.toList() ?: emptyList()) as List<X509Certificate>
        } catch (e: Exception) {
            emptyList()
        }
        val leaf = certs.firstOrNull() ?: return
        val port = runCatching { session.peerPort }.getOrDefault(-1)
        val problems = analyzeProblems(certs)
        val fp = fingerprint(leaf)
        if (fp == lastUntrustedFingerprint) problems += Problem.UNTRUSTED
        if (!hostnameMatches) problems += Problem.HOSTNAME_MISMATCH
        val pinned = fp == lastPinnedFingerprint
        if (pinned) {
            // Совпал с ранее закреплённым: «самоподписанность» и имя хоста — не проблема.
            problems -= setOf(Problem.SELF_SIGNED, Problem.UNTRUSTED, Problem.HOSTNAME_MISMATCH)
        }
        put(certInfo(hostname, if (port > 0) port else 443, leaf, fp, problems, pinned))
    }

    private fun certInfo(
        host: String, port: Int, leaf: X509Certificate, fp: String,
        problems: Set<Problem>, pinned: Boolean
    ) = CertInfo(
        host = host,
        port = port,
        subject = leaf.subjectX500Principal.name,
        issuer = leaf.issuerX500Principal.name,
        notBeforeEpochMs = leaf.notBefore.time,
        notAfterEpochMs = leaf.notAfter.time,
        fingerprintSha256 = fp,
        problems = problems,
        pinned = pinned
    )

    private fun analyzeProblems(chain: List<X509Certificate>): MutableSet<Problem> {
        val problems = mutableSetOf<Problem>()
        val now = System.currentTimeMillis()
        for (cert in chain) {
            if (now > cert.notAfter.time) problems += Problem.EXPIRED
            if (now < cert.notBefore.time) problems += Problem.NOT_YET_VALID
        }
        val leaf = chain.firstOrNull()
        if (leaf != null && leaf.subjectX500Principal == leaf.issuerX500Principal) {
            problems += Problem.SELF_SIGNED
        }
        if (chain.size == 1 && leaf != null &&
            leaf.subjectX500Principal == leaf.issuerX500Principal
        ) {
            // single self-signed cert is covered above; nothing extra needed
        }
        return problems
    }

    internal fun fingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
