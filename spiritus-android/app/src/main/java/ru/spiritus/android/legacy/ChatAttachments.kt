@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Работа с вложениями: скачивание (с расшифровкой SECRET), сохранение на устройство, меню ⋮, превью перед отправкой.
// Вынесено из ChatScreens.kt (задача #3), поведение не менялось.

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import android.media.MediaScannerConnection
import android.provider.MediaStore
import android.content.ContentValues
import android.widget.Toast
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.downloads.FileDownloads
import ru.spiritus.android.legacy.components.AttachmentCache
import java.io.File

internal fun openFile(context: Context, file: File, mime: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime.ifBlank { "*/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}

/** Копирует скачанный файл в галерею/загрузки устройства (без сети — мгновенно). */
internal suspend fun saveFileToDevice(
    context: android.content.Context,
    file: File,
    att: AttachmentResponse
): Boolean = withContext(Dispatchers.IO) {
    if (!file.exists() || file.length() == 0L) return@withContext false
    val mime = att.contentType.ifBlank { "application/octet-stream" }
    val displayName = att.fileName.ifBlank { att.id }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val (relativePath, collection) = when {
            mime.startsWith("image/") -> "Pictures/Spiritus" to MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            mime.startsWith("video/") -> "Movies/Spiritus" to MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            mime.startsWith("audio/") -> "Music/Spiritus" to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> "Download/Spiritus" to MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values) ?: return@withContext false
        val copied = context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
            true
        } ?: false
        if (!copied) return@withContext false
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
        true
    } else {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Spiritus")
            .apply { mkdirs() }
        val dest = File(dir, displayName)
        file.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
        true
    }
}

/** Saves an attachment (decrypted when needed) into the device gallery/downloads. */
internal suspend fun saveAttachmentToDevice(
    context: android.content.Context,
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray?
): Boolean = withContext(Dispatchers.IO) {
    val file = runCatching {
        downloadPossiblyDecrypted(context, vm, att.id, att.fileName.ifBlank { att.id }, secretKey)
    }.getOrNull() ?: return@withContext false
    saveFileToDevice(context, file, att)
}

/** ⋮ context menu on an attachment: download to device / open externally. */
@Composable
internal fun AttachmentActionsMenu(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val downloads by FileDownloads.state.collectAsState()
    val busy = downloads.containsKey(att.id)

    Box(modifier) {
        Box(
            Modifier.size(30.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
                .clickable(enabled = !busy) { open = true },
            contentAlignment = Alignment.Center
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Color.White)
            } else {
                Icon(Icons.Filled.MoreVert, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_download)) },
                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                onClick = {
                    open = false
                    // Скачивание идёт с прогресс-баром на пузыре (пауза/отмена — там же).
                    FileDownloads.start(
                        key = att.id,
                        block = { report ->
                            downloadPossiblyDecrypted(context, vm, att.id, att.fileName.ifBlank { att.id }, secretKey, report)
                        },
                        onDone = { file ->
                            val ok = file != null && saveFileToDevice(context, file, att)
                            Toast.makeText(
                                context,
                                context.getString(if (ok) R.string.downloads_saved else R.string.downloads_failed),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        cleanup = { AttachmentCache.file(context, "att_${att.id}.enc.part").delete() }
                    )
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_open_file)) },
                leadingIcon = { Icon(Icons.Filled.OpenInNew, contentDescription = null) },
                onClick = {
                    open = false
                    FileDownloads.start(
                        key = att.id,
                        block = { report ->
                            downloadPossiblyDecrypted(context, vm, att.id, att.fileName.ifBlank { att.id }, secretKey, report)
                        },
                        onDone = { file ->
                            if (file != null) openFile(context, file, att.contentType)
                        },
                        cleanup = { AttachmentCache.file(context, "att_${att.id}.enc.part").delete() }
                    )
                }
            )
        }
    }
}

/**
 * #24: лежит ли вложение уже в кэше — политика автозагрузки не должна качать его заново.
 * Расшифровка SECRET идёт локально из скачанного шифротекста, поэтому сети не требуется.
 */
internal fun isAttachmentCached(context: Context, attachmentId: String): Boolean {
    val enc = AttachmentCache.file(context, "att_$attachmentId.enc")
    return enc.exists() && enc.length() > 0L
}

/**
 * Downloads an attachment (cached in filesDir), decrypting it first when a SECRET session
 * key is given. Частичный файл переживает паузу: следующий запуск продолжает его по Range
 * (сервер отвечает 206), проигнорировал — пишет заново.
 */
internal suspend fun downloadPossiblyDecrypted(
    context: android.content.Context,
    vm: MainViewModel,
    attachmentId: String,
    suggestedName: String,
    secretKey: ByteArray?,
    onProgress: ((read: Long, total: Long) -> Unit)? = null
): File {
    val safeName = suggestedName.ifBlank { attachmentId }
    return withContext(Dispatchers.IO) {
        val encFile = AttachmentCache.file(context, "att_$attachmentId.enc")
        if (!encFile.exists() || encFile.length() == 0L) {
            val part = AttachmentCache.file(context, "att_$attachmentId.enc.part")
            vm.api.downloadAttachmentTo(attachmentId, part, part.length(), onProgress)
            if (!part.exists() || part.length() == 0L) error("empty download: $attachmentId")
            if (!part.renameTo(encFile)) error("cannot finalize download: $attachmentId")
        }
        if (secretKey == null) {
            encFile
        } else {
            val plain = AttachmentCache.file(context, "att_$attachmentId.plain")
            if (!plain.exists() || plain.length() == 0L) {
                val decrypted = SecretCrypto.decryptFile(secretKey, encFile.readBytes())
                if (decrypted != null) plain.writeBytes(decrypted) else encFile.copyTo(plain, overwrite = true)
            }
            plain
        }
    }
}

/** Одна страница предпросмотра: видео, картинка или иконка файла (#167). */
@Composable
private fun AttachPreviewPage(uri: Uri, trim: Pair<Long, Long>? = null) {
    val context = LocalContext.current
    val mime = remember(uri) { context.contentResolver.getType(uri) ?: "" }
    val isVideo = mime.startsWith("video")
    if (isVideo) {
        var view by remember { mutableStateOf<android.widget.VideoView?>(null) }
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                android.widget.VideoView(ctx).apply {
                    setVideoURI(uri)
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener { seekTo(0); start() }
                    view = this
                }
            },
            onRelease = { it.stopPlayback() },
            modifier = Modifier.fillMaxSize()
        )
        // #167: превью крутит выбранный для обрезки отрезок.
        androidx.compose.runtime.LaunchedEffect(view, trim) {
            val v = view ?: return@LaunchedEffect
            val (s, e) = trim ?: return@LaunchedEffect
            v.seekTo(s.toInt())
            v.start()
            while (true) {
                kotlinx.coroutines.delay(150)
                if (v.currentPosition >= e || v.currentPosition < s - 500) v.seekTo(s.toInt())
            }
        }
    } else if (mime.startsWith("image")) {
        val bitmapState by produceState<android.graphics.Bitmap?>(null, uri) {
            value = withContext(Dispatchers.IO) {
                decodeSampled({ context.contentResolver.openInputStream(uri) }, 1600)
            }
        }
        val bmp = bitmapState
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator(color = Color.White)
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.InsertDriveFile, contentDescription = null,
                tint = Color.White, modifier = Modifier.size(72.dp)
            )
            val name = remember(uri) {
                runCatching { readUriParts(context, uri).second }.getOrDefault(uri.lastPathSegment ?: "")
            }
            Text(name, color = Color.White, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun AttachPreviewDialog(
    uris: List<Uri>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    caption: androidx.compose.ui.text.input.TextFieldValue,
    onCaptionChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    compress: Boolean,
    onCompressChange: (Boolean) -> Unit,
    sending: Boolean,
    onDismiss: () -> Unit,
    /** Отправить выбранные медиа (исключённые кружком не входят). */
    onSend: (List<Uri>) -> Unit,
    /** #167: «⋮ → Отправить как файлы» — без сжатия, документом. */
    onSendAsFiles: ((List<Uri>) -> Unit)? = null,
    /** #167: заменить медиа на позиции (обрезанное видео). */
    onReplace: ((Int, Uri) -> Unit)? = null
) {
    val context = LocalContext.current
    val safeIndex = index.coerceIn(0, (uris.size - 1).coerceAtLeast(0))
    val uri = uris.getOrNull(safeIndex) ?: return
    var removed by remember(uris) { mutableStateOf<Set<Uri>>(emptySet()) }
    // #167: обрезка видео — диапазон на каждое видео; режем при отправке.
    var durations by remember(uris) { mutableStateOf<Map<Uri, Long>>(emptyMap()) }
    var trims by remember(uris) { mutableStateOf<Map<Uri, Pair<Long, Long>>>(emptyMap()) }
    var trimming by remember { mutableStateOf(false) }
    val trimScope = androidx.compose.runtime.rememberCoroutineScope()
    val currentIsVideoForTrim = remember(uri) { (context.contentResolver.getType(uri) ?: "").startsWith("video/") }
    androidx.compose.runtime.LaunchedEffect(uri) {
        if (currentIsVideoForTrim && uri !in durations) {
            val d = withContext(Dispatchers.IO) { ru.spiritus.android.core.VideoTrim.durationMs(context, uri) }
            durations = durations + (uri to d)
        }
    }
    /** Применить обрезки к выбранным видео и передать итоговый список дальше. */
    fun withTrims(selected: List<Uri>, then: (List<Uri>) -> Unit) {
        val pending = selected.filter { u ->
            val r = trims[u]; val d = durations[u]
            r != null && d != null && !ru.spiritus.android.core.VideoTrim.isFullRange(r.first, r.second, d)
        }
        if (pending.isEmpty()) { then(selected); return }
        trimming = true
        trimScope.launch {
            val mapped = selected.map { u ->
                if (u !in pending) return@map u
                val (s0, e0) = trims.getValue(u)
                val out = java.io.File(context.cacheDir, "shared/${System.nanoTime()}/trimmed.mp4")
                val ok = withContext(Dispatchers.IO) { ru.spiritus.android.core.VideoTrim.trim(context, u, s0, e0, out) }
                if (ok) androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
                else null
            }
            trimming = false
            if (mapped.any { it == null }) {
                android.widget.Toast.makeText(context, context.getString(R.string.video_trim_failed), android.widget.Toast.LENGTH_SHORT).show()
            } else {
                then(mapped.filterNotNull())
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_cancel), tint = Color.White)
                }
                Text(
                    "${safeIndex + 1} / ${uris.size}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                // #167: редактор фото (поворот, кадр, кисть).
                val currentIsImage = remember(uri) {
                    (context.contentResolver.getType(uri) ?: "").let { it.startsWith("image/") && it != "image/gif" }
                }
                var editing by remember { mutableStateOf(false) }
                if (onReplace != null && currentIsImage) {
                    IconButton(onClick = { editing = true }, enabled = !sending) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.photo_edit), tint = Color.White
                        )
                    }
                }
                if (editing && onReplace != null) {
                    PhotoEditorDialog(
                        uri = uri,
                        onDismiss = { editing = false },
                        onEdited = { edited ->
                            editing = false
                            onReplace(safeIndex, edited)
                        }
                    )
                }
                if (onSendAsFiles != null) {
                    var moreOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { moreOpen = true }, enabled = !sending) {
                            Icon(
                                androidx.compose.material.icons.Icons.Filled.MoreVert,
                                contentDescription = null, tint = Color.White
                            )
                        }
                        androidx.compose.material3.DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(stringResource(R.string.attach_send_as_files)) },
                                leadingIcon = {
                                    Icon(androidx.compose.material.icons.Icons.Filled.InsertDriveFile, contentDescription = null)
                                },
                                onClick = {
                                    moreOpen = false
                                    withTrims(uris.filter { it !in removed }, onSendAsFiles)
                                }
                            )
                        }
                    }
                }
            }
            // #167: листание медиа свайпом (HorizontalPager) + исключение отдельных медиа из отправки.
            val pagerState = androidx.compose.foundation.pager.rememberPagerState(
                initialPage = safeIndex
            ) { uris.size }
            androidx.compose.runtime.LaunchedEffect(safeIndex) {
                if (pagerState.currentPage != safeIndex) pagerState.animateScrollToPage(safeIndex)
            }
            androidx.compose.runtime.LaunchedEffect(pagerState) {
                androidx.compose.runtime.snapshotFlow { pagerState.currentPage }.collect { page ->
                    if (page != safeIndex) onIndexChange(page)
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                androidx.compose.foundation.pager.HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    key = { uris[it].toString() }
                ) { page ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AttachPreviewPage(uris[page], trims[uris[page]])
                    }
                }
                // Кружок выбора в углу: выключенное медиа в отправку не попадает (минимум одно).
                if (uris.size > 1) {
                    val included = uri !in removed
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp)
                            .clip(CircleShape)
                            .background(if (included) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.5f))
                            .border(2.dp, Color.White, CircleShape)
                            .clickable {
                                if (included && uris.size - removed.size > 1) removed = removed + uri
                                else if (!included) removed = removed - uri
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (included) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
            val trimDuration = durations[uri]
            if (currentIsVideoForTrim && trimDuration != null) {
                VideoTrimBar(
                    uri = uri,
                    durationMs = trimDuration,
                    range = trims[uri] ?: (0L to trimDuration),
                    onRangeChange = { r -> trims = trims + (uri to r) },
                    enabled = !sending && !trimming,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            if (uris.size > 1) {
                LazyRow(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(uris, key = { _, u -> u.toString() }) { i, u ->
                        val thumb = rememberMediaThumbnail(u)
                        Box(
                            Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color.DarkGray)
                                .alpha(if (u in removed) 0.35f else 1f)
                                .then(
                                    if (i == safeIndex) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .clickable { onIndexChange(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = thumb
                            if (bmp != null) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                            } else {
                                Text("•", color = Color.White)
                            }
                        }
                    }
                }
            }
            val hasCompressible = remember(uris) {
                uris.any { MediaCompress.isCompressible(context.contentResolver.getType(it)) }
            }
            if (hasCompressible) {
                Row(
                    Modifier.fillMaxWidth().clickable { onCompressChange(!compress) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(checked = compress, onCheckedChange = onCompressChange)
                    Text(
                        stringResource(R.string.attach_compress),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = onCaptionChange,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                    placeholder = { Text(stringResource(R.string.chat_message_hint)) },
                    modifier = Modifier.weight(1f),
                    maxLines = 3
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { withTrims(uris.filter { it !in removed }, onSend) },
                    enabled = !sending && !trimming,
                    shape = CircleShape,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    modifier = Modifier.size(52.dp)
                ) {
                    if (sending || trimming) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White)
                    else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.common_send))
                }
            }
        }
    }
}

// ---------------- Comments screen ----------------

internal fun readUriParts(context: Context, uri: Uri): Triple<ByteArray, String, String> {
    var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) fileName = c.getString(idx) ?: fileName
        }
    }
    val mime = context.contentResolver.getType(uri) ?: when (fileName.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "m4a", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
    val bytes = context.contentResolver.openInputStream(uri)?.readBytes() ?: ByteArray(0)
    return Triple(bytes, fileName, mime)
}

/** #73: оптимистичное превью отправляемого изображения с прогрессом загрузки и отменой. */
@Composable
internal fun PendingImageBubble(uri: Uri, progress: Float?, onCancel: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            decodeSampled({ context.contentResolver.openInputStream(uri) }, 1600)
        }
    }
    Box(
        Modifier.fillMaxWidth()
            .heightIn(max = 320.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth(),
                contentScale = ContentScale.Fit
            )
        }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.3f)))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (progress != null) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(0.6f)
                )
                Text("${(progress * 100).toInt()}%", color = Color.White)
            } else {
                CircularProgressIndicator(color = Color.White)
            }
        }
        IconButton(onClick = onCancel, modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_cancel), tint = Color.White)
        }
    }
}

/** #166: отправляемый файл (не картинка): имя, линейный прогресс с процентом и отмена. */
@Composable
internal fun PendingFileBubble(name: String, progress: Float?, onCancel: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(0.8f)
    ) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                if (progress != null) {
                    androidx.compose.material3.LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("${(progress.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_cancel))
            }
        }
    }
}
