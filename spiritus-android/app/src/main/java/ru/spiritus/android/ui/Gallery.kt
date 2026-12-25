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
suspend fun loadRecentMedia(context: Context, limit: Int = 120): List<GalleryItem> = loadMediaPage(context, null, 0, limit)

/** Папка (альбом) галереи: `BUCKET_ID`, имя, число файлов и превью (самый свежий файл). */
data class GalleryBucket(val id: Long?, val name: String, val count: Int, val cover: Uri?)

/** Размер страницы галереи (#588). */
const val GALLERY_PAGE = 90

/** Пора ли подгружать следующую страницу: до конца загруженного осталось меньше `ahead` ячеек. */
fun shouldLoadMore(lastVisible: Int, loaded: Int, total: Int, loading: Boolean, ahead: Int = 30): Boolean =
    !loading && loaded < total && lastVisible >= loaded - ahead

/** Добавляет страницу к списку без дублей по Uri (MediaStore мог измениться между запросами). */
fun appendPage(current: List<GalleryItem>, page: List<GalleryItem>): List<GalleryItem> {
    if (page.isEmpty()) return current
    val seen = current.mapTo(HashSet()) { it.uri }
    return current + page.filter { seen.add(it.uri) }
}

/** Папки из строк (id, имя, uri обложки): группировка по id, «Все» первой, остальные по убыванию количества. */
fun buildBuckets(rows: List<Triple<Long, String, Uri>>, allName: String): List<GalleryBucket> {
    val byId = LinkedHashMap<Long, MutableList<Triple<Long, String, Uri>>>()
    for (r in rows) byId.getOrPut(r.first) { mutableListOf() } += r
    val folders = byId.values.map { GalleryBucket(it[0].first, it[0].second.ifBlank { "?" }, it.size, it[0].third) }
        .sortedByDescending { it.count }
    val all = GalleryBucket(null, allName, rows.size, rows.firstOrNull()?.third)
    return listOf(all) + folders
}

/** Выбор сохраняется при смене папки: переключает uri в списке выбранных. */
fun toggleSelection(selected: List<Uri>, uri: Uri): List<Uri> = if (uri in selected) selected - uri else selected + uri

private fun mediaBase(video: Boolean): Uri =
    if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

/** Количество фото/видео в папке (null — во всех). */
suspend fun countMedia(context: Context, bucketId: Long?): Int = withContext(Dispatchers.IO) {
    val (sel, args) = mediaSelection(bucketId)
    runCatching {
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"), arrayOf(MediaStore.Files.FileColumns._ID),
            Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, sel)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            }, null
        )?.use { it.count } ?: 0
    }.getOrDefault(0)
}

private fun mediaSelection(bucketId: Long?): Pair<String, Array<String>> {
    var sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
    val args = mutableListOf(
        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
    )
    if (bucketId != null) { sel += " AND bucket_id = ?"; args += bucketId.toString() }
    return sel to args.toTypedArray()
}

/** Папки с количеством и превью (#588). Один проход по медиа, новые первыми. */
suspend fun loadBuckets(context: Context, allName: String): List<GalleryBucket> = withContext(Dispatchers.IO) {
    val rows = mutableListOf<Triple<Long, String, Uri>>()
    val (sel, args) = mediaSelection(null)
    runCatching {
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, "bucket_id", "bucket_display_name"),
            Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, sel)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")
            }, null
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val type = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val bid = c.getColumnIndexOrThrow("bucket_id")
            val bn = c.getColumnIndexOrThrow("bucket_display_name")
            while (c.moveToNext()) {
                val video = c.getInt(type) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                rows += Triple(c.getLong(bid), c.getString(bn).orEmpty(), ContentUris.withAppendedId(mediaBase(video), c.getLong(id)))
            }
        }
    }
    buildBuckets(rows, allName)
}

/** Страница галереи: `offset`/`limit` через Bundle (LIMIT в sortOrder на Android 11+ запрещён), `bucketId` — фильтр папки. */
suspend fun loadMediaPage(context: Context, bucketId: Long?, offset: Int, limit: Int = GALLERY_PAGE): List<GalleryItem> =
    withContext(Dispatchers.IO) {
        val filesUri = MediaStore.Files.getContentUri("external")
        // #167: длительность видео (колонка duration в Files есть с Android 10).
        val withDuration = android.os.Build.VERSION.SDK_INT >= 29
        val projection = if (withDuration) {
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, "duration")
        } else {
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE)
        }
        val (selection, selArgs) = mediaSelection(bucketId)
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selArgs)
            putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(MediaStore.Files.FileColumns.DATE_ADDED))
            putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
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
