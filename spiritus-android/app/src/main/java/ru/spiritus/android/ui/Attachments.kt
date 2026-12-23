package ru.spiritus.android.ui

// Вложения без UI: скачивание (с расшифровкой SECRET), кэш, сохранение на устройство, открытие (#253 — из legacy/ChatAttachments).

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.data.AttachmentResponse
import java.io.File

/** Открыть файл внешним приложением. Никогда не роняет процесс (#284): нет пути у FileProvider — тост. */
fun openFile(context: Context, file: File, mime: String) {
    val uri = runCatching { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file) }
        .getOrElse {
            ru.spiritus.android.core.AppLog.w("files", "no FileProvider root for ${file.parentFile?.name}", it)
            android.widget.Toast.makeText(context, context.getString(ru.spiritus.android.R.string.common_error_generic), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime.ifBlank { "*/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}

/** Копирует скачанный файл в галерею/загрузки устройства (без сети — мгновенно). */
suspend fun saveFileToDevice(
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
suspend fun saveAttachmentToDevice(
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

/**
 * #24: лежит ли вложение уже в кэше — политика автозагрузки не должна качать его заново.
 * Расшифровка SECRET идёт локально из скачанного шифротекста, поэтому сети не требуется.
 */
fun isAttachmentCached(context: Context, attachmentId: String): Boolean {
    val enc = AttachmentCache.file(context, "att_$attachmentId.enc")
    return enc.exists() && enc.length() > 0L
}

/**
 * Downloads an attachment (cached in filesDir), decrypting it first when a SECRET session
 * key is given. Частичный файл переживает паузу: следующий запуск продолжает его по Range
 * (сервер отвечает 206), проигнорировал — пишет заново.
 */
suspend fun downloadPossiblyDecrypted(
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

fun readUriParts(context: Context, uri: Uri): Triple<ByteArray, String, String> {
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
