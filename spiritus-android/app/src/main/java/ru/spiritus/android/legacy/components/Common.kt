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

@Composable
fun rememberLocale(): Locale {
    val context = LocalContext.current
    return remember(context.resources.configuration) {
        context.resources.configuration.locales.get(0) ?: Locale.getDefault()
    }
}
