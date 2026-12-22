package ru.spiritus.android.ui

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

/* Своя галерея вложений: последние фото/видео из MediaStore и миниатюры (без UI). */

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

fun loadThumbnail(context: Context, uri: Uri): Bitmap? {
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

/** m:ss (или h:mm:ss) для длительности видео в галерее (#167). */
fun formatGalleryDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
