package ru.spiritus.android.ui

import android.content.Context
import android.graphics.Bitmap
import ru.spiritus.android.R
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.UserResponse
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/* Форматирование и тексты ошибок — общее для всех экранов (без UI-фреймворка). */

// ---------- localized error text ----------

fun apiErrorText(context: Context, e: Throwable?): String {
    if (e == null) return context.getString(R.string.common_error_generic)
    if (e is ApiException) {
        return when (e.status) {
            401 -> context.getString(R.string.auth_session_expired)
            403 -> e.message ?: context.getString(R.string.common_error_generic)
            0 -> context.getString(R.string.server_unreachable)
            in 500..599 -> context.getString(R.string.common_server_error)
            else -> {
                val details = e.details.filter { it.isNotBlank() && it != e.message }
                if (details.isNotEmpty()) "${e.message}: ${details.joinToString("; ")}"
                else e.message ?: context.getString(R.string.common_error_generic)
            }
        }
    }
    return e.message ?: context.getString(R.string.common_error_generic)
}

// ---------- dates / presence ----------

fun parseInstant(iso: String?): Instant? =
    iso?.let { runCatching { Instant.parse(it) }.getOrNull() }

fun localeOf(context: Context): Locale =
    context.resources.configuration.locales.get(0) ?: Locale.getDefault()

fun formatTimeOfDay(iso: String?, locale: Locale): String {
    val instant = parseInstant(iso) ?: return ""
    val formatter = DateTimeFormatter.ofPattern("HH:mm", locale)
    return formatter.format(instant.atZone(ZoneId.systemDefault()))
}

fun formatChatListTime(iso: String?, locale: Locale): String {
    val instant = parseInstant(iso) ?: return ""
    val zoned = instant.atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val date = zoned.toLocalDate()
    return when (date) {
        today -> DateTimeFormatter.ofPattern("HH:mm", locale).format(zoned)
        today.minusDays(1) -> if (locale.language == "ru") "вчера" else "yesterday"
        else -> if (date.year == today.year) {
            DateTimeFormatter.ofPattern("d MMM", locale).format(zoned)
        } else {
            DateTimeFormatter.ofPattern("dd.MM.yy", locale).format(zoned)
        }
    }
}

fun formatFullDateTime(iso: String?, locale: Locale): String {
    val instant = parseInstant(iso) ?: return iso ?: ""
    val zoned = instant.atZone(ZoneId.systemDefault())
    val pattern = if (locale.language == "ru") "d MMM yyyy, HH:mm" else "MMM d, yyyy, HH:mm"
    return DateTimeFormatter.ofPattern(pattern, locale).format(zoned)
}

fun formatDateOnly(iso: String?, locale: Locale): String {
    val instant = parseInstant(iso) ?: return ""
    return DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        .format(instant.atZone(ZoneId.systemDefault()))
}

fun presenceText(context: Context, online: Boolean, lastSeenAt: String?): String {
    // kept for callers without resource access at hand
    return if (online) "online" else lastSeenAt ?: ""
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

fun formatDuration(durationSec: Int?): String {
    if (durationSec == null || durationSec <= 0) return ""
    val m = durationSec / 60
    val s = durationSec % 60
    return if (m > 0) "$m:${"%02d".format(s)}" else "0:${"%02d".format(s)}"
}

fun userSubtitle(user: UserResponse, locale: Locale): String {
    if (user.online) return ""
    val seen = user.lastSeenAt ?: return ""
    return formatChatListTime(seen, locale)
}

// ---------- адрес сервера ----------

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
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank()) return null
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
    // drop any path beyond the origin: users paste the origin
    val portPart = if (uri.port > 0) ":${uri.port}" else ""
    return "${uri.scheme.lowercase()}://${uri.host}$portPart"
}
