package ru.spiritus.android.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/* Разрешения: проверка и открытие настроек приложения (запрос — App.requestPermissions). */

/**
 * Разрешения «по мере необходимости» (ROADMAP 3.1): запрашиваются в момент действия,
 * а при отказе «навсегда» показывается диалог со ссылкой в настройки приложения.
 */
object AppPermissions {
    fun has(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Фото/видео для своей галереи вложений. На Android 14+ — с частичным доступом «выбранные фото». */
    fun media(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** Полный доступ к медиа (без ограничения «выбранными»). */
    fun hasFullMedia(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 33 ->
            has(context, Manifest.permission.READ_MEDIA_IMAGES) && has(context, Manifest.permission.READ_MEDIA_VIDEO)
        else -> has(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** Android 14+: пользователь дал доступ только к выбранным фото. */
    fun hasPartialMedia(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 34 && !hasFullMedia(context) &&
            has(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

    fun hasAnyMedia(context: Context): Boolean = hasFullMedia(context) || hasPartialMedia(context)

    /** #468: Android 14+ — право показывать входящий звонок поверх блокировки (до 14 выдано при установке). */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = context.getSystemService(android.app.NotificationManager::class.java) ?: return true
        return nm.canUseFullScreenIntent()
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT < 34) return
        val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { openAppSettings(context) }
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
