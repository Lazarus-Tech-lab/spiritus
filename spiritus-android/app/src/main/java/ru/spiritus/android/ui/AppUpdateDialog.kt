package ru.spiritus.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.AppUpdater
import java.io.File

/**
 * Предложение обновить приложение (релизы GitHub, см. [AppUpdater]).
 * Проверка — при каждом возврате в приложение, но не чаще раза в 6 часов.
 */
@Composable
fun AppUpdateDialog() {
    val context = LocalContext.current
    val updater = remember { AppUpdater(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var update by remember { mutableStateOf<AppUpdater.UpdateInfo?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (update == null && updater.shouldAutoCheck()) {
                update = updater.check()
            }
            // Вернулись из настроек «Установка неизвестных приложений» — продолжаем установку.
            val apk = downloaded
            if (apk != null && updater.canInstall()) {
                downloaded = null
                updater.install(apk)
            }
        }
    }

    val info = update ?: return

    fun installOrAskPermission(apk: File) {
        if (updater.canInstall()) {
            updater.install(apk)
        } else {
            downloaded = apk
            updater.openInstallPermissionSettings()
        }
    }

    AlertDialog(
        onDismissRequest = { if (progress == null) update = null },
        title = { Text(stringResource(R.string.update_title, info.versionName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.update_text), style = MaterialTheme.typography.bodyMedium)
                info.notes?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())
                    )
                }
                progress?.let {
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = progress == null,
                onClick = {
                    error = null
                    progress = 0f
                    scope.launch {
                        try {
                            val apk = updater.download(info) { p -> progress = p }
                            progress = null
                            installOrAskPermission(apk)
                        } catch (e: Exception) {
                            progress = null
                            error = context.getString(R.string.update_failed, e.message ?: e.javaClass.simpleName)
                        }
                    }
                }
            ) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = {
            TextButton(
                enabled = progress == null,
                onClick = {
                    updater.postpone(info.versionCode)
                    update = null
                }
            ) { Text(stringResource(R.string.update_later)) }
        }
    )
}
