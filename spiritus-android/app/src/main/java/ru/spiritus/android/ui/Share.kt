package ru.spiritus.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import ru.spiritus.android.R

/** Что прислали через «Поделиться» (ROADMAP 2.3): файлы уже скопированы в кэш приложения. */
data class SharePayload(val uris: List<Uri>, val text: String?)

object ShareIntents {
    fun isShare(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE

    /** Разбирает ACTION_SEND/SEND_MULTIPLE; вызывать вне главного потока (копирование файлов). */
    fun parse(context: Context, intent: Intent): SharePayload? {
        val streams: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.streamExtra())
            Intent.ACTION_SEND_MULTIPLE -> intent.streamListExtra()
            else -> emptyList()
        }
        val copied = streams.take(10).mapNotNull { MediaCompress.copyToCache(context, it) }
        val text = listOfNotNull(
            intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() && streams.isEmpty() },
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        ).joinToString("\n").ifBlank { null }
        if (copied.isEmpty() && text == null) return null
        return SharePayload(copied, text)
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamExtra(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun Intent.streamListExtra(): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableArrayListExtra(Intent.EXTRA_STREAM)) ?: emptyList()
}


/** Отложенное «Поделиться»: выбранный пакет ждёт выбора чата, потом — открытия этого чата. */
object PendingShare {
    var pending: SharePayload? = null
    var target: Pair<String, SharePayload>? = null
    fun takeFor(chatId: String): SharePayload? = target?.takeIf { it.first == chatId }?.second.also { if (it != null) target = null }
}
