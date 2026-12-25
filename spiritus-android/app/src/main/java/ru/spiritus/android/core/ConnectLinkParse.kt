package ru.spiritus.android.core

/**
 * #51: ссылка со страницы `/invite` — `spiritus://connect?host=<хост>&port=<порт>[&scheme=http]`.
 * Возвращает адрес сервера (`https://host[:port]`) или null, если это не такая ссылка.
 * Отпечаток сертификата в ссылке не передаётся: TOFU работает как обычно (правило 4).
 */
private val CONNECT_RE = Regex("^spiritus://connect/?\\?(.+)$", RegexOption.IGNORE_CASE)
private val HOST_RE = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$|^\\[[0-9A-Fa-f:]+]$")

fun parseConnectUrl(url: String?): String? {
    val s = url?.trim()?.substringBefore('#') ?: return null
    val query = CONNECT_RE.matchEntire(s)?.groupValues?.get(1) ?: return null
    val params = query.split('&').mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else it.substring(0, i).lowercase() to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }.toMap()
    val host = params["host"]?.trim()?.takeIf { HOST_RE.matches(it) } ?: return null
    val port = params["port"]?.trim()?.takeIf { it.isNotEmpty() }?.let { p ->
        p.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    }
    val scheme = if (params["scheme"].equals("http", true)) "http" else "https"
    return "$scheme://$host" + (port?.let { ":$it" } ?: "")
}
