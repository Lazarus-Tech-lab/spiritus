package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import java.io.InputStream

/** Элемент своей галереи: Uri из MediaStore.Images/Video (у них корректный getType). */
data class GalleryItem(val uri: Uri, val isVideo: Boolean, val durationMs: Long = 0L)

/**
 * Последние фото/видео устройства (MediaStore), новые сверху.
 * LIMIT в sortOrder Android 11+ отвергает — лимит через Bundle и счётчик курсора.
 */
suspend fun loadRecentMedia(context: Context, limit: Int = 120): List<GalleryItem> =
    withContext(Dispatchers.IO) {
        val filesUri = MediaStore.Files.getContentUri("external")
        // #167: длительность видео (колонка duration в Files есть с Android 10).
        val withDuration = android.os.Build.VERSION.SDK_INT >= 29
        val projection = if (withDuration) {
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, "duration")
        } else {
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE)
        }
        val args = Bundle().apply {
            putString(
                ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
            )
            putStringArray(
                ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                arrayOf(
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
                )
            )
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Files.FileColumns.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            // Старые провайдеры понимают только sql-сортировку.
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")
        }
        val items = mutableListOf<GalleryItem>()
        runCatching {
            context.contentResolver.query(filesUri, projection, args, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val typeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val durIdx = if (withDuration) cursor.getColumnIndex("duration") else -1
                while (cursor.moveToNext() && items.size < limit) {
                    val id = cursor.getLong(idIdx)
                    val video = cursor.getInt(typeIdx) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    val duration = if (video && durIdx >= 0) cursor.getLong(durIdx) else 0L
                    items += GalleryItem(ContentUris.withAppendedId(base, id), video, duration)
                }
            }
        }
        items
    }

@Composable
fun rememberMediaThumbnail(uri: Uri): Bitmap? {
    val context = LocalContext.current
    val state by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { loadThumbnail(context, uri) }
    }
    return state
}

private fun loadThumbnail(context: Context, uri: Uri): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { context.contentResolver.loadThumbnail(uri, Size(256, 256), null) }.getOrNull()?.let { return it }
    }
    return decodeSampled({ context.contentResolver.openInputStream(uri) }, 256)
}

/** Декодирует картинку с уменьшением; поток открывается дважды (границы, затем пиксели). */
fun decodeSampled(open: () -> InputStream?, maxSize: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { open()?.use { BitmapFactory.decodeStream(it, null, bounds) } }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxSize || bounds.outHeight / (sample * 2) >= maxSize) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { open()?.use { BitmapFactory.decodeStream(it, null, opts) } }.getOrNull()
}

/**
 * Вложения как в Telegram (ROADMAP 2.5): сетка последних фото/видео с камерой первой ячейкой,
 * мультивыбор с номерами, снизу «Галерея · Файл». Доступ к медиа запрашивается при открытии;
 * при частичном доступе (Android 14) — «Выбрать ещё»; без доступа — системный пикер.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachGallerySheet(
    onDismiss: () -> Unit,
    onCameraClick: () -> Unit,
    onSystemPickerClick: () -> Unit,
    onFileClick: () -> Unit,
    onConfirm: (List<Uri>) -> Unit
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var media by remember { mutableStateOf<List<GalleryItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var hasAccess by remember { mutableStateOf(AppPermissions.hasAnyMedia(context)) }
    var partial by remember { mutableStateOf(AppPermissions.hasPartialMedia(context)) }

    val requestMedia = rememberPermissionRequest(
        permissions = AppPermissions.media(),
        deniedText = R.string.perm_media_denied,
        isGranted = { AppPermissions.hasAnyMedia(it) }
    ) {
        hasAccess = AppPermissions.hasAnyMedia(context)
        partial = AppPermissions.hasPartialMedia(context)
        reloadTick++
    }

    LaunchedEffect(Unit) { if (!hasAccess) requestMedia() }
    LaunchedEffect(hasAccess, reloadTick) {
        if (hasAccess) media = loadRecentMedia(context)
        loaded = true
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            if (partial) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.attach_partial_access),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { requestMedia() }) { Text(stringResource(R.string.attach_pick_more)) }
                }
            }
            if (!hasAccess) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
                ) {
                    Icon(
                        Icons.Filled.PhotoLibrary, contentDescription = null,
                        modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(R.string.attach_no_access),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = { requestMedia() }) { Text(stringResource(R.string.attach_allow_access)) }
                    TextButton(onClick = onSystemPickerClick) { Text(stringResource(R.string.attach_system_picker)) }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    item(key = "camera") {
                        Box(
                            Modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable(onClick = onCameraClick),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.CameraAlt, contentDescription = stringResource(R.string.attach_camera),
                                modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    items(media, key = { it.uri.toString() }) { item ->
                        val order = selected.indexOf(item.uri)
                        GalleryCell(item, order) {
                            selected = if (order >= 0) selected - item.uri else selected + item.uri
                        }
                    }
                    if (loaded && media.isEmpty()) {
                        item(key = "empty") {
                            Box(Modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.attach_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (!loaded) {
                    Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (selected.isNotEmpty()) {
                Button(
                    onClick = { onConfirm(selected) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                ) {
                    Icon(Icons.Filled.Send, contentDescription = null)
                    Text(" " + stringResource(R.string.attach_send_count, selected.size))
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onSystemPickerClick, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Photo, contentDescription = null)
                        Text(" " + stringResource(R.string.attach_gallery))
                    }
                    OutlinedButton(onClick = onFileClick, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.InsertDriveFile, contentDescription = null)
                        Text(" " + stringResource(R.string.attach_file))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GalleryCell(item: GalleryItem, order: Int, onClick: () -> Unit) {
    val isSelected = order >= 0
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                else Modifier
            )
            // #167: долгое нажатие тоже выделяет медиа.
            .combinedClickable(onClick = onClick, onLongClick = onClick)
    ) {
        val bmp = rememberMediaThumbnail(item.uri)
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
        }
        if (item.isVideo) {
            Icon(
                Icons.Filled.Videocam, contentDescription = null, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(18.dp)
            )
            if (item.durationMs > 0) {
                Text(
                    formatGalleryDuration(item.durationMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp)
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.25f),
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                .border(1.5.dp, Color.White, CircleShape)
        ) {
            if (isSelected) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        (order + 1).toString(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

/** m:ss (или h:mm:ss) для длительности видео в галерее (#167). */
internal fun formatGalleryDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
