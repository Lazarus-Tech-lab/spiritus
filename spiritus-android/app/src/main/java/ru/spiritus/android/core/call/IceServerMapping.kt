package ru.spiritus.android.core.call

import ru.spiritus.android.data.IceServerDto

/**
 * Промежуточная модель ICE-сервера (без org.webrtc — чтобы проверять в JVM).
 * [insecureTls] — `turns:`: сервер на самоподписанном сертификате (правило 4 CLAUDE.md), проверку
 * сертификата отключаем через TLS_CERT_POLICY_INSECURE_NO_CHECK.
 */
data class IceServerSpec(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
    val insecureTls: Boolean = false,
)

/**
 * DTO сервера → список [IceServerSpec]. `turns:` отделяется в собственную запись (политика TLS задаётся
 * на сервер целиком), `stun:`/`turn:` не меняются. Пустой список — пустой результат: остаются только
 * host-кандидаты (публичный STUN третьих лиц не подставляем).
 */
fun mapIceServers(servers: List<IceServerDto>): List<IceServerSpec> {
    val out = ArrayList<IceServerSpec>()
    for (s in servers) {
        val urls = s.urls.map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) continue
        val user = s.username?.takeIf { it.isNotEmpty() }
        val cred = s.credential?.takeIf { it.isNotEmpty() }
        val (tls, plain) = urls.partition { it.startsWith("turns:", ignoreCase = true) }
        if (plain.isNotEmpty()) out += IceServerSpec(plain, user, cred, insecureTls = false)
        if (tls.isNotEmpty()) out += IceServerSpec(tls, user, cred, insecureTls = true)
    }
    return out
}
