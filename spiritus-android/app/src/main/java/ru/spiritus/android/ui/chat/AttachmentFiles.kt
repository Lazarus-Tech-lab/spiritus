package ru.spiritus.android.ui.chat

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.downloads.FileDownloads
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.MainViewModel

/* Файлы вложений: скачивание (с расшифровкой SECRET), сохранение на устройство, открытие. */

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


/** Скачать вложение с прогрессом на пузыре (пауза и отмена — там же) и передать файл в [onDone]. */
internal fun startDownload(context: Context, vm: MainViewModel, att: AttachmentResponse, secretKey: ByteArray?, onDone: suspend (File?) -> Unit) =
    FileDownloads.start(
        key = att.id,
        block = { report -> downloadPossiblyDecrypted(context, vm, att.id, att.fileName, secretKey, report) },
        onDone = onDone,
        cleanup = { AttachmentCache.file(context, "att_${att.id}.enc.part").delete() },
    )

/** Скачать и открыть во внешнем приложении. */
internal fun downloadAndOpen(context: Context, vm: MainViewModel, att: AttachmentResponse, secretKey: ByteArray?) =
    startDownload(context, vm, att, secretKey) { file -> if (file != null) openFile(context, file, att.contentType) }

/** Скачать и сохранить в галерею/загрузки. */
internal fun downloadAndSave(context: Context, vm: MainViewModel, att: AttachmentResponse, secretKey: ByteArray?, toast: (CharSequence) -> Unit) =
    startDownload(context, vm, att, secretKey) { file ->
        val ok = file != null && saveFileToDevice(context, file, att)
        toast(context.getString(if (ok) R.string.downloads_saved else R.string.downloads_failed))
    }
