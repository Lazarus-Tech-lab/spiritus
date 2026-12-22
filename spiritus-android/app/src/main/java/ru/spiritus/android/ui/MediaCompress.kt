package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Сжатие фото перед отправкой (как «Сжать изображение» в Telegram): длинная сторона
 * до [MAX_SIDE] px, JPEG q=[QUALITY], с учётом EXIF-поворота. GIF/WebP/видео/файлы
 * не трогаем; если сжатие не уменьшило файл — отправляем оригинал.
 */
object MediaCompress {
    const val MAX_SIDE = 2560
    const val QUALITY = 85
    private const val SMALL_BYTES = 400 * 1024L

    private val compressible = setOf("image/jpeg", "image/jpg", "image/png", "image/heic", "image/heif")

    fun isCompressible(mime: String?): Boolean = mime != null && mime.lowercase() in compressible

    /** Возвращает Uri сжатого файла в cache/ или исходный [uri], если сжимать не нужно/не вышло. */
    suspend fun prepare(context: Context, uri: Uri): Uri = withContext(Dispatchers.IO) {
        runCatching { compress(context, uri) }.getOrNull() ?: uri
    }

    private fun compress(context: Context, uri: Uri): Uri? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        if (!isCompressible(mime)) return null
        val originalSize = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longSide <= MAX_SIDE && originalSize in 0..SMALL_BYTES) return null

        var sample = 1
        while (longSide / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null

        val rotation = resolver.openInputStream(uri)?.use { input ->
            when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f

        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
        val matrix = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (rotation != 0f) postRotate(rotation)
        }
        val transformed = if (matrix.isIdentity) decoded
        else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        // PNG с прозрачностью — на белый фон (JPEG без альфы).
        val opaque = if (transformed.hasAlpha()) {
            Bitmap.createBitmap(transformed.width, transformed.height, Bitmap.Config.RGB_565).also {
                val canvas = Canvas(it)
                canvas.drawColor(android.graphics.Color.WHITE)
                canvas.drawBitmap(transformed, 0f, 0f, null)
            }
        } else transformed

        val dir = File(context.cacheDir, "compressed").apply { mkdirs() }
        val baseName = queryName(context, uri)?.substringBeforeLast('.')?.ifBlank { null } ?: "photo"
        val out = File(dir, "${baseName}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(out).use { opaque.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        if (opaque !== transformed) opaque.recycle()
        if (transformed !== decoded) transformed.recycle()
        decoded.recycle()

        if (originalSize > 0 && out.length() >= originalSize && rotation == 0f) {
            out.delete()
            return null
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
    }

    private fun queryName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /**
     * Копирует содержимое [uri] (буфер обмена, клавиатура, «Поделиться») во внутренний кэш:
     * временное право на чтение может пропасть раньше, чем пользователь нажмёт «Отправить».
     */
    fun copyToCache(context: Context, uri: Uri, maxBytes: Long = 100L * 1024 * 1024): Uri? = runCatching {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        // FileProvider определяет тип по расширению — без него файл уйдёт как octet-stream.
        val name = (queryName(context, uri) ?: ("shared_" + System.currentTimeMillis()))
            .let { if ('.' in it) it else it + extensionFor(mime) }
        val dir = File(context.cacheDir, "shared/${System.nanoTime()}").apply { mkdirs() }
        val dest = File(dir, name.replace('/', '_'))
        resolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) error("too large")
                    output.write(buf, 0, n)
                }
            }
        } ?: return null
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
    }.getOrNull()

    private fun extensionFor(mime: String?): String = when (mime?.lowercase()) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/gif" -> ".gif"
        "image/webp" -> ".webp"
        "video/mp4" -> ".mp4"
        else -> ""
    }
}
