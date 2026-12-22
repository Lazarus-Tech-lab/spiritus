package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.content.Context
import android.widget.Toast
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.AppUpdater
import java.io.File

/**
 * Состояние диалога обновления: updater, найденное обновление и прогресс/результат.
 *
 * Единый экземпляр для авто-проверки (по интервалу) и ручной проверки (#127):
 * в настройках есть пункт «Проверить обновления», который вызывает
 * [requestManualCheck] — он игнорирует «Позже» ([AppUpdater.check] с
 * respectPostpone = false) и интервал.
 */
class AppUpdateState(context: Context) {
    private val app = context.applicationContext
    val updater = AppUpdater(app)
    var update by mutableStateOf<AppUpdater.UpdateInfo?>(null)
    var progress by mutableStateOf<Float?>(null)
    var downloaded by mutableStateOf<File?>(null)
    var error by mutableStateOf<String?>(null)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Ручная проверка обновлений: [AppUpdater.checkDetailed] с respectPostpone = false.
     * Если обновлений нет — тост «Обновлений нет»; если проверить не удалось (нет сети) —
     * свой тост, иначе молчание было бы неотличимо от «всё актуально» (#127).
     */
    fun requestManualCheck() {
        scope.launch {
            when (val result = updater.checkDetailed(respectPostpone = false)) {
                is AppUpdater.CheckResult.Update -> update = result.info
                AppUpdater.CheckResult.UpToDate -> showToast(R.string.update_none)
                AppUpdater.CheckResult.Failed -> showToast(R.string.update_check_failed)
            }
        }
    }

    private fun showToast(resId: Int) {
        Toast.makeText(app, app.getString(resId), Toast.LENGTH_SHORT).show()
    }

    /** Авто-проверка по интервалу; результат сохраняется в [update]. */
    fun requestAutoCheckIfDue() {
        if (update == null && updater.shouldAutoCheck()) {
            scope.launch {
                val info = updater.check()
                if (info != null) update = info
            }
        }
    }

    fun postpone(versionCode: Int) {
        updater.postpone(versionCode)
    }

    fun canInstall(): Boolean = updater.canInstall()

    fun install(apk: File) {
        updater.install(apk)
    }

    fun openInstallPermissionSettings() {
        updater.openInstallPermissionSettings()
    }
}

/**
 * Предложение обновить приложение (релизы GitHub, см. [AppUpdater]).
 * Проверка — при каждом возврате в приложение, но не чаще раза в 6 часов.
 * Ручная проверка — из настроек (#127): [AppUpdateState.requestManualCheck].
 */
@Composable
fun AppUpdateDialog(state: AppUpdateState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(Unit) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            state.requestAutoCheckIfDue()
            // Вернулись из настроек «Установка неизвестных приложений» — продолжаем установку.
            val apk = state.downloaded
            if (apk != null && state.canInstall()) {
                state.downloaded = null
                state.install(apk)
            }
        }
    }

    val info = state.update ?: return

    fun installOrAskPermission(apk: File) {
        if (state.canInstall()) {
            state.install(apk)
        } else {
            state.downloaded = apk
            state.openInstallPermissionSettings()
        }
    }

    AlertDialog(
        onDismissRequest = { if (state.progress == null) state.update = null },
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
                state.progress?.let {
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                }
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = state.progress == null,
                onClick = {
                    state.error = null
                    state.progress = 0f
                    scope.launch {
                        try {
                            val apk = state.updater.download(info) { p -> state.progress = p }
                            state.progress = null
                            installOrAskPermission(apk)
                        } catch (e: Exception) {
                            state.progress = null
                            state.error = context.getString(R.string.update_failed, e.message ?: e.javaClass.simpleName)
                        }
                    }
                }
            ) { Text(stringResource(R.string.update_install)) }
        },
        dismissButton = {
            TextButton(
                enabled = state.progress == null,
                onClick = {
                    state.postpone(info.versionCode)
                    state.update = null
                }
            ) { Text(stringResource(R.string.update_later)) }
        }
    )
}
