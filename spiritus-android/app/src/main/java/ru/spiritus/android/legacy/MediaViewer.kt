package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.legacy.components.DiskImageCache
import ru.spiritus.android.legacy.components.RemoteImage
import ru.spiritus.android.legacy.components.formatFileSize
import java.io.File

/**
 * Полноэкранный просмотр фото чата (ROADMAP 2.5): свайп между фото, щипок/двойной тап —
 * зум, «Сохранить в галерею». Тап по фото прячет/показывает панель.
 */
@Composable
fun MediaViewer(
    vm: MainViewModel,
    images: List<AttachmentResponse>,
    initial: AttachmentResponse,
    secretKey: ByteArray?,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = remember(images, initial) { if (images.any { it.id == initial.id }) images else listOf(initial) }
    val pager = rememberPagerState(initialPage = list.indexOfFirst { it.id == initial.id }.coerceAtLeast(0)) { list.size }
    var chromeVisible by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // #24: полноразмерное фото грузится само, только если это разрешено для текущей сети
    // и размер в лимите; иначе — кнопка «Скачать» (в кэше фото показывается всегда).
    val autoConfig by vm.settings.autoDownload.collectAsState(initial = AutoDownloadConfig.DEFAULT)
    val isWifi = rememberIsWifi()

    // #165: свайп вниз закрывает просмотр (как в Telegram): картинка уезжает, фон гаснет.
    var dragY by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val fadeRangePx = with(density) { 360.dp.toPx() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = (1f - kotlin.math.abs(dragY) / fadeRangePx).coerceIn(0.2f, 1f)))
                .pointerInput(zoomed) {
                    if (zoomed) return@pointerInput
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (kotlin.math.abs(dragY) > dismissThresholdPx) onDismiss() else dragY = 0f
                        },
                        onDragCancel = { dragY = 0f }
                    ) { change, amount ->
                        change.consume()
                        dragY += amount
                    }
                }
        ) {
            HorizontalPager(
                state = pager,
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize().graphicsLayer(translationY = dragY),
                key = { list[it].id }
            ) { page ->
                ZoomableImage(
                    path = "/api/attachments/${list[page].id}/content?variant=original",
                    sizeBytes = list[page].sizeBytes,
                    autoAllowed = autoConfig.allows(MediaKind.PHOTO, list[page].sizeBytes, isWifi),
                    secretKey = secretKey,
                    onZoomChanged = { if (page == pager.currentPage) zoomed = it },
                    onTap = { chromeVisible = !chromeVisible }
                )
            }
            if (chromeVisible && dragY == 0f) {
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                    }
                    Text(
                        if (list.size > 1) "${pager.currentPage + 1} / ${list.size}" else "",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        enabled = !saving,
                        onClick = {
                            val att = list[pager.currentPage]
                            saving = true
                            scope.launch {
                                val ok = runCatching { saveToGallery(context, vm, att, secretKey) }.getOrDefault(false)
                                saving = false
                                onMessage(context.getString(if (ok) R.string.media_saved else R.string.media_save_failed))
                            }
                        }
                    ) {
                        if (saving) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.media_save), tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    path: String,
    sizeBytes: Long,
    autoAllowed: Boolean,
    secretKey: ByteArray?,
    onZoomChanged: (Boolean) -> Unit,
    onTap: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }
    // #24: автозагрузка фото выключена — не качаем молча, показываем кнопку «Скачать».
    // Уже скачанное (диск-кэш) показываем всегда — политика не должна прятать кэш.
    var confirmed by remember(path) { mutableStateOf(false) }
    val cached by produceState(initialValue = false, path) {
        value = withContext(Dispatchers.IO) { DiskImageCache.has(context, path) }
    }
    val showImage = confirmed || cached || autoAllowed
    fun applyScale(s: Float) {
        scale = s.coerceIn(1f, 5f)
        if (scale == 1f) offset = Offset.Zero
        onZoomChanged(scale > 1f)
    }
    // Жесты (тап/щипок/листание) вешаем только на само фото: кнопке загрузки они не нужны.
    val gestures = if (!showImage) {
        Modifier.fillMaxSize()
    } else {
        Modifier
            .fillMaxSize()
            .pointerInput(path) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { applyScale(if (scale > 1f) 1f else 2.5f) }
                )
            }
            .pointerInput(path) {
                // Свой цикл жестов: щипок всегда, перетаскивание — только при увеличении,
                // иначе свайп достаётся пейджеру (листание фото).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val multiTouch = event.changes.count { it.pressed } > 1
                        if (multiTouch || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            applyScale(scale * zoom)
                            if (scale > 1f) {
                                val maxX = size.width * (scale - 1f) / 2f
                                val maxY = size.height * (scale - 1f) / 2f
                                offset = Offset(
                                    (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    }

    Box(gestures, contentAlignment = Alignment.Center) {
        if (showImage) {
            RemoteImage(
                path = path,
                modifier = Modifier.fillMaxSize().graphicsLayer(
                    scaleX = scale, scaleY = scale,
                    translationX = offset.x, translationY = offset.y
                ),
                authenticated = true,
                showPlaceholder = false,
                indicatorOnDark = true,
                contentScale = ContentScale.Fit,
                transformBytes = secretKey?.let { key -> { data -> SecretCrypto.decryptFile(key, data) } }
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    Icons.Filled.Download, contentDescription = null,
                    tint = Color.White, modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.action_download),
                    color = Color.White, style = MaterialTheme.typography.titleMedium
                )
                Text(
                    formatFileSize(sizeBytes),
                    color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    stringResource(R.string.autodl_off_hint),
                    color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { confirmed = true }) {
                    Text(stringResource(R.string.action_download))
                }
            }
        }
    }
}

/** Android 10+: MediaStore без разрешений, в Pictures/Spiritus. Старше — в папку приложения. */
private suspend fun saveToGallery(
    context: Context,
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray?
): Boolean = withContext(Dispatchers.IO) {
    val file: File = downloadPossiblyDecrypted(context, vm, att.id, att.fileName, secretKey)
    val mime = att.contentType.ifBlank { "image/jpeg" }
    val name = att.fileName.ifBlank { "spiritus_${att.id}.jpg" }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Spiritus")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            ?: return@withContext false
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        true
    } else {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: return@withContext false
        file.copyTo(File(dir, name), overwrite = true)
        true
    }
}
