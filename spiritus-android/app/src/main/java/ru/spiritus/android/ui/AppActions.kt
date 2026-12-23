package ru.spiritus.android.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import ru.spiritus.android.BuildConfig
import ru.spiritus.android.R
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.ServerConfig

/** Версия приложения (versionName). */
fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""

/** #87: собрать журнал в файл и открыть «Поделиться» (почта, мессенджер, файлы). */
fun shareAppLogs(context: Context) {
    val version = appVersion(context).ifBlank { "?" }
    val file = AppLog.export(context, version)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Spiritus logs $version")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_send_logs)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * «Пригласить друзей» (#51): текст приглашения с адресом нашего сервера и ссылкой на
 * скачивание приложения (последний релиз), чтобы друг подключился туда же.
 */
fun inviteFriends(context: Context, server: ServerConfig?) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, inviteText(context, server))
    }, context.getString(R.string.drawer_invite)))
}

fun inviteText(context: Context, server: ServerConfig?): String = buildString {
    append(context.getString(R.string.invite_text))
    if (server != null) append("\n").append(context.getString(R.string.redesign_invite_server, server.apiUrl))
    append("\n").append(context.getString(R.string.redesign_invite_app, "https://github.com/${BuildConfig.UPDATE_REPO}/releases/latest"))
}
