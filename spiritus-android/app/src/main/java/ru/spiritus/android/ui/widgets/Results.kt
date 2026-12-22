package ru.spiritus.android.ui.widgets

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.findActivity
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.confirm

private var resultKey = 0

/** Запустить системный экран/запрос и получить ответ в колбэке (без предварительной регистрации). */
fun <I, O> Context.startForResult(contract: ActivityResultContract<I, O>, input: I, onResult: (O) -> Unit) {
    val activity = findActivity() as? ComponentActivity ?: return
    lateinit var launcher: ActivityResultLauncher<I>
    launcher = activity.activityResultRegistry.register("kit_result_${resultKey++}", contract) { out ->
        launcher.unregister()
        onResult(out)
    }
    runCatching { launcher.launch(input) }.onFailure { launcher.unregister() }
}

/**
 * Запросить [permissions] в момент действия (ROADMAP 3.1). [isGranted] решает, достаточно ли выданного
 * (для медиа хватает частичного доступа). Отказ без возможности повторного системного запроса →
 * диалог с [deniedText] и кнопкой «Открыть настройки».
 */
fun Context.requestPermissions(
    overlays: OverlayHost,
    permissions: Array<String>,
    deniedText: Int,
    isGranted: (Context) -> Boolean = { ctx -> permissions.all { AppPermissions.has(ctx, it) } },
    onResult: (Boolean) -> Unit = {},
) {
    if (permissions.isEmpty() || isGranted(this)) { onResult(true); return }
    startForResult(ActivityResultContracts.RequestMultiplePermissions(), permissions) {
        val granted = isGranted(this)
        if (!granted) {
            val activity = findActivity()
            val canAskAgain = activity != null &&
                permissions.any { p -> !AppPermissions.has(this, p) && activity.shouldShowRequestPermissionRationale(p) }
            if (!canAskAgain) overlays.confirm(this, getString(R.string.perm_denied_title), getString(deniedText), getString(R.string.perm_open_settings)) {
                AppPermissions.openAppSettings(this)
            }
        }
        onResult(granted)
    }
}

/** Вызывать [block] при каждом возврате в приложение, пока экран жив. */
fun AppScreen.onResumed(block: () -> Unit) {
    val activity = context.findActivity() as? ComponentActivity ?: return
    val observer = object : DefaultLifecycleObserver { override fun onResume(owner: LifecycleOwner) = block() }
    activity.lifecycle.addObserver(observer)
    onDispose { activity.lifecycle.removeObserver(observer) }
}
