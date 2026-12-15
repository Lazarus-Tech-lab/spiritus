package ru.spiritus.android.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.UserResponse
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

@Composable
fun presenceLabel(online: Boolean, lastSeenAt: String?): String {
    val locale = LocalContext.current.resources.configuration.locales.get(0) ?: Locale.getDefault()
    return if (online) {
        stringResource(R.string.presence_online)
    } else {
        val seen = lastSeenAt?.let { formatChatListTime(it, locale) } ?: ""
        if (seen.isBlank()) stringResource(R.string.presence_offline)
        else stringResource(R.string.presence_last_seen, seen)
    }
}

// ---------- images ----------

object BitmapCache {
    private val cache = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean =
            size > 64
    }

    @Synchronized
    fun get(key: String): Bitmap? = cache[key]

    @Synchronized
    fun put(key: String, bitmap: Bitmap) {
        cache[key] = bitmap
    }
}

/** Loads an image from the configured server (Bearer-authenticated). */
@Composable
fun RemoteImage(
    path: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    authenticated: Boolean = true,
    showPlaceholder: Boolean = true,
    transformBytes: ((ByteArray) -> ByteArray?)? = null,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val api = remember(context) { (context.applicationContext as SpiritusApp).container.api }
    var bitmap by remember(path) { mutableStateOf(path?.let { BitmapCache.get(it) }) }
    LaunchedEffect(path) {
        if (path.isNullOrBlank() || bitmap != null) return@LaunchedEffect
        var bytes = runCatching { api.downloadBytes(path, authenticated) }.getOrNull() ?: return@LaunchedEffect
        if (transformBytes != null) {
            bytes = withContext(Dispatchers.IO) { runCatching { transformBytes(bytes) }.getOrNull() }
                ?: return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        } ?: return@LaunchedEffect
        BitmapCache.put(path, decoded)
        bitmap = decoded
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    } else if (showPlaceholder) {
        Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        Box(modifier = modifier)
    }
}

private val avatarColors = listOf(
    Color(0xFFD32F2F), Color(0xFF7B1FA2), Color(0xFF303F9F), Color(0xFF0288D1),
    Color(0xFF00796B), Color(0xFF689F38), Color(0xFFAFB42B), Color(0xFFF57C00),
    Color(0xFFE64A19), Color(0xFFC2185B), Color(0xFF5D4037), Color(0xFF455A64)
)

fun avatarColorFor(seed: String): Color {
    var h = 0
    for (ch in seed) h = h * 31 + ch.code
    return avatarColors[kotlin.math.abs(h) % avatarColors.size]
}

@Composable
fun AvatarCircle(
    displayName: String,
    avatarUrl: String?,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
    authenticated: Boolean = false,
    version: String? = null
) {
    val hasAvatar = !avatarUrl.isNullOrBlank()
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(avatarColorFor(displayName.ifBlank { "?" })),
        contentAlignment = Alignment.Center
    ) {
        // Initial letter is always drawn; the photo is layered on top when
        // present and simply stays invisible while loading / on failure.
        Text(
            text = displayName.trim().firstOrNull()?.uppercase() ?: "?",
            color = Color.White,
            style = if (size >= 48.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        if (hasAvatar) {
            RemoteImage(
                path = if (version != null && avatarUrl != null && !avatarUrl.contains('?')) {
                    avatarUrl + "?v=" + java.net.URLEncoder.encode(version, "UTF-8")
                } else avatarUrl,
                modifier = Modifier.fillMaxSize(),
                authenticated = authenticated,
                showPlaceholder = false
            )
        }
    }
}

/** Online dot overlay for avatars. */
@Composable
fun OnlineDot(online: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(if (online) Color(0xFF4CAF50) else MaterialTheme.colorScheme.surfaceVariant)
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

@Composable
fun EmptyPlaceholder(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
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

@Composable
fun rememberLocale(): Locale {
    val context = LocalContext.current
    return remember(context.resources.configuration) {
        context.resources.configuration.locales.get(0) ?: Locale.getDefault()
    }
}
