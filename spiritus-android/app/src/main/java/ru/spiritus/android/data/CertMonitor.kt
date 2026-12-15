package ru.spiritus.android.data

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
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Certificate validation that only *warns*: the connection proceeds even when
 * the peer certificate is expired, self-signed, untrusted or mismatched, but
 * every problem is recorded here and surfaced in the UI (banner + details).
 * This supports user-run Spiritus servers with custom/self-signed certs.
 */
class CertMonitor {

    enum class Problem {
        SELF_SIGNED, UNTRUSTED, EXPIRED, NOT_YET_VALID, HOSTNAME_MISMATCH, OTHER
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
        val checkedAtEpochMs: Long = System.currentTimeMillis()
    ) {
        val isValid: Boolean get() = problems.isEmpty()
    }

    private val _infos = MutableStateFlow<Map<String, CertInfo>>(emptyMap())
    val infos: StateFlow<Map<String, CertInfo>> = _infos.asStateFlow()

    // Verdict of the system trust manager for the most recent chain it saw.
    @Volatile private var lastUntrustedFingerprint: String? = null
    @Volatile private var lastTrustError: String? = null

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

    // ---------- trust manager (warn-only) ----------

    private val defaultTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as java.security.KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    val trustManager: X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
            defaultTrustManager.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            try {
                defaultTrustManager.checkServerTrusted(chain, authType)
                lastUntrustedFingerprint = null
                lastTrustError = null
            } catch (e: CertificateException) {
                // Warn-only: remember why the system rejected the chain, but
                // do not abort the handshake.
                val leaf = chain.firstOrNull()
                lastUntrustedFingerprint = leaf?.let { fingerprint(it) }
                lastTrustError = e.message
            }
            // accepted (or warned) either way
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            defaultTrustManager.acceptedIssuers
    }

    val socketFactory: SSLSocketFactory by lazy {
        val context = javax.net.ssl.SSLContext.getInstance("TLS")
        context.init(null, arrayOf(trustManager), null)
        context.socketFactory
    }

    // ---------- hostname verifier (warn-only) ----------

    val hostnameVerifier: HostnameVerifier = HostnameVerifier { hostname, session ->
        val ok = try {
            OkHostnameVerifier.verify(hostname, session)
        } catch (e: SSLPeerUnverifiedException) {
            false
        }
        recordFromSession(hostname, session, hostnameMatches = ok)
        true // warn-only: proceed regardless, problems are shown in the UI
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
        put(
            CertInfo(
                host = hostname,
                port = if (port > 0) port else 443,
                subject = leaf.subjectX500Principal.name,
                issuer = leaf.issuerX500Principal.name,
                notBeforeEpochMs = leaf.notBefore.time,
                notAfterEpochMs = leaf.notAfter.time,
                fingerprintSha256 = fp,
                problems = problems
            )
        )
    }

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

    private fun fingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
