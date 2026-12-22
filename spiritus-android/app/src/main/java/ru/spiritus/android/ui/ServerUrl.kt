package ru.spiritus.android.ui

import java.net.URI

/* Адрес сервера: нормализация ввода пользователя. */

fun normalizeServerUrl(raw: String): String? {
    var url = raw.trim()
    if (url.isEmpty()) return null
    if (!url.contains("://")) {
        val hostPart = url.substringBefore('/')
        url = if (hostPart.contains("localhost") || hostPart.firstOrNull()?.isDigit() == true ||
            hostPart.contains(':') || !hostPart.contains('.')
        ) {
            "http://$url"
        } else {
            "https://$url"
        }
    }
    url = url.trimEnd('/')
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank()) return null
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
    // drop any path beyond the origin: users paste the origin
    val portPart = if (uri.port > 0) ":${uri.port}" else ""
    return "${uri.scheme.lowercase()}://${uri.host}$portPart"
}
