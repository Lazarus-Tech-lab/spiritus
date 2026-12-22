package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import ru.spiritus.android.R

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

/**
 * Возвращает функцию «запросить [permissions]». [isGranted] решает, достаточно ли выданного
 * (например, для медиа хватает частичного доступа). Отказ без возможности повторного
 * системного запроса → диалог с [deniedText] и кнопкой «Открыть настройки».
 */
@Composable
fun rememberPermissionRequest(
    permissions: Array<String>,
    deniedText: Int,
    isGranted: (Context) -> Boolean = { ctx -> permissions.all { AppPermissions.has(ctx, it) } },
    onResult: (granted: Boolean) -> Unit = {}
): () -> Unit {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val currentIsGranted by rememberUpdatedState(isGranted)
    var showSettings by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = currentIsGranted(context)
        if (!granted) {
            val activity = context.findActivity()
            val canAskAgain = activity != null &&
                permissions.any { p -> !AppPermissions.has(context, p) && activity.shouldShowRequestPermissionRationale(p) }
            if (!canAskAgain) showSettings = true
        }
        currentOnResult(granted)
    }
    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text(stringResource(R.string.perm_denied_title)) },
            text = { Text(stringResource(deniedText)) },
            confirmButton = {
                TextButton(onClick = {
                    showSettings = false
                    AppPermissions.openAppSettings(context)
                }) { Text(stringResource(R.string.perm_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
    return remember(launcher) { { launcher.launch(permissions) } }
}
