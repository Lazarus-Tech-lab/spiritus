package ru.spiritus.android.legacy.components

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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

/** Persisted aspect ratios (w/h) per attachment id, so bubbles reserve the
 *  right height before the image arrives and do not jump on (re)load. */
object AttachmentAspectStore {
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences("img_aspects", android.content.Context.MODE_PRIVATE)

    fun get(context: android.content.Context, attachmentId: String?): Float? {
        if (attachmentId.isNullOrBlank()) return null
        val raw = prefs(context).getString("a_$attachmentId", null) ?: return null
        return raw.toFloatOrNull()
    }

    fun put(context: android.content.Context, attachmentId: String?, width: Int, height: Int) {
        if (attachmentId.isNullOrBlank() || width <= 0 || height <= 0) return
        prefs(context).edit().putString("a_$attachmentId", (width.toFloat() / height.toFloat()).toString()).apply()
    }

    fun attachmentIdFromPath(path: String?): String? {
        if (path == null) return null
        val marker = "/attachments/"
        val idx = path.indexOf(marker)
        if (idx < 0) return null
        val rest = path.substring(idx + marker.length)
        return rest.substringBefore('/').substringBefore('?').takeIf { it.isNotBlank() }
    }
}

/**
 * Persistent on-disk cache for attachment files (stickers, video notes,
 * downloads): lives in filesDir so the system cache evictor cannot drop it.
 * Files are keyed by a caller-provided stable name (usually the attachment id).
 */
object AttachmentCache {
    fun dir(context: android.content.Context): java.io.File =
        java.io.File(context.filesDir, "attachments_cache").apply { mkdirs() }

    fun file(context: android.content.Context, key: String): java.io.File =
        java.io.File(dir(context), key.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    /** Returns the cached file, downloading it via [downloader] on first use. */
    suspend fun obtain(
        context: android.content.Context,
        key: String,
        downloader: suspend (java.io.File) -> Unit
    ): java.io.File {
        val target = file(context, key)
        if (target.exists() && target.length() > 0) return target
        val tmp = java.io.File(dir(context), key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".part")
        downloader(tmp)
        if (tmp.exists() && tmp.length() > 0) {
            tmp.renameTo(target)
        }
        return target
    }
}

/** On-disk cache of downloaded image bytes (survives process restarts). */
object DiskImageCache {
    private fun fileFor(context: android.content.Context, path: String): java.io.File {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(path.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) } + ".bin"
        val dir = java.io.File(context.cacheDir, "imgcache").apply { mkdirs() }
        return java.io.File(dir, name)
    }

    /** #24: лежит ли картинка уже в кэше — без чтения байтов (нужно для политики автозагрузки). */
    fun has(context: android.content.Context, path: String): Boolean {
        val file = fileFor(context, path)
        return file.exists() && file.length() > 0L
    }

    fun read(context: android.content.Context, path: String): ByteArray? {
        val file = fileFor(context, path)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun write(context: android.content.Context, path: String, bytes: ByteArray) {
        runCatching { fileFor(context, path).writeBytes(bytes) }
    }
}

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
    contentScale: ContentScale = ContentScale.Crop,
    fitWidth: Boolean = false,
    /** #164: на тёмном фоне (просмотрщик) пока нет картинки — показываем загрузку/ошибку белым. */
    indicatorOnDark: Boolean = false
) {
    val context = LocalContext.current
    val api = remember(context) { (context.applicationContext as SpiritusApp).container.api }
    var bitmap by remember(path) { mutableStateOf(path?.let { BitmapCache.get(it) }) }
    // #73: без явного статуса загрузки медиа-бабл в чате выглядел пустым и плоским.
    var failed by remember(path) { mutableStateOf(false) }
    var loading by remember(path) { mutableStateOf(false) }
    // #100: диск-кэш включён и при transformBytes — храним сырые байты (для SECRET это шифротекст,
    // расшифровка выполняется заново при показе), ключ — путь вложения.
    LaunchedEffect(path) {
        if (path.isNullOrBlank() || bitmap != null) return@LaunchedEffect
        loading = true
        val cachedBytes = withContext(Dispatchers.IO) { runCatching { DiskImageCache.read(context, path) }.getOrNull() }
        var bytes = cachedBytes
            ?: runCatching { api.downloadBytes(path, authenticated) }.getOrNull()
            ?: run { failed = true; loading = false; return@LaunchedEffect }
        if (cachedBytes == null) {
            withContext(Dispatchers.IO) { runCatching { DiskImageCache.write(context, path, bytes) } }
        }
        if (transformBytes != null) {
            bytes = withContext(Dispatchers.IO) { runCatching { transformBytes(bytes) }.getOrNull() }
                ?: run { failed = true; loading = false; return@LaunchedEffect }
        }
        val decoded = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        } ?: run { failed = true; loading = false; return@LaunchedEffect }
        loading = false
        BitmapCache.put(path, decoded)
        AttachmentAspectStore.put(context, AttachmentAspectStore.attachmentIdFromPath(path), decoded.width, decoded.height)
        bitmap = decoded
    }
    val bmp = bitmap
    if (bmp != null) {
        val effectiveModifier = if (fitWidth && bmp.height > 0) {
            modifier
                .fillMaxWidth()
                .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
        } else {
            modifier
        }
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = effectiveModifier,
            contentScale = contentScale
        )
    } else if (showPlaceholder) {
        val reservedAspect = if (fitWidth) {
            AttachmentAspectStore.get(context, AttachmentAspectStore.attachmentIdFromPath(path))
        } else null
        // #73: неизвестные пропорции резервируем как 4:3, чтобы бабл не был плоским,
        // и показываем загрузку/ошибку вместо пустоты.
        val aspect = reservedAspect?.takeIf { it > 0f } ?: if (fitWidth) 4f / 3f else null
        Box(
            modifier = if (aspect != null) {
                modifier.fillMaxWidth().aspectRatio(aspect)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            } else {
                modifier.background(MaterialTheme.colorScheme.surfaceVariant)
            },
            contentAlignment = Alignment.Center
        ) {
            if (fitWidth) {
                if (failed) {
                    Icon(
                        Icons.Filled.BrokenImage, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp)
                    )
                } else if (loading) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                }
            }
        }
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            if (indicatorOnDark) {
                if (failed) {
                    Icon(
                        Icons.Filled.BrokenImage, contentDescription = null,
                        tint = Color.White, modifier = Modifier.size(40.dp)
                    )
                } else {
                    CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)
                }
            }
        }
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
