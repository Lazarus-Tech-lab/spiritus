package ru.spiritus.android.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.data.AppUpdateWork
import ru.spiritus.android.data.AppUpdater
import ru.spiritus.android.data.CertMonitor
import ru.spiritus.android.data.UpdateNotes
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.text
import java.io.File

/**
 * Обновление приложения из релизов GitHub (#127, перенос `AppUpdateDialog`): авто-проверка не
 * чаще раза в 6 ч при возврате в приложение, ручная — из настроек (тост «Обновлений нет» /
 * «Не удалось проверить»). Диалог: заметки, «Установить» (прогресс скачивания), «Позже».
 */
class AppUpdates(private val app: App) {
    private val ctx: Context get() = app.context
    private val updater = AppUpdater(ctx.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var showing = false

    fun manualCheck() = scope.launch {
        when (val r = updater.checkDetailed(respectPostpone = false)) {
            is AppUpdater.CheckResult.Update -> show(r.info)
            AppUpdater.CheckResult.UpToDate -> toast(R.string.update_none)
            AppUpdater.CheckResult.Failed -> toast(R.string.update_check_failed)
        }
    }

    /** Возврат в приложение: авто-проверка и продолжение установки после выдачи разрешения. */
    fun onResume() {
        updater.cleanupInstalled()
        if (AppUpdateWork.pendingInstall && updater.canInstall()) {
            AppUpdateWork.pendingInstall = false
            AppUpdateWork.readyApk(ctx.applicationContext, updater.installedVersionCode)?.let { updater.install(it) }
        }
        if (!showing && updater.shouldAutoCheck()) scope.launch { updater.check()?.let { show(it) } }
    }

    /** Уведомление о прогрессе (Android 13+) запрашиваем при нажатии «Обновить»; отказ не мешает — видна плашка. */
    private fun startDownload(info: AppUpdater.UpdateInfo) {
        val appCtx = ctx.applicationContext
        val ready = updater.readyFile(info)
        if (ready != null) { AppUpdateWork.install(updater, ready); return }
        if (Build.VERSION.SDK_INT >= 33 && !AppPermissions.has(ctx, Manifest.permission.POST_NOTIFICATIONS)) {
            app.launch(ActivityResultContracts.RequestPermission(), Manifest.permission.POST_NOTIFICATIONS) { AppUpdateWork.start(appCtx, info) }
        } else AppUpdateWork.start(appCtx, info)
    }

    private fun toast(res: Int) = Toast.makeText(ctx, ctx.getString(res), Toast.LENGTH_SHORT).show()

    /** #733: «Что нового» берём с сервера (склейка версий между установленной и новой); нет/ошибка — без заметок. */
    private suspend fun serverNotes(info: AppUpdater.UpdateInfo): String? {
        val from = ru.spiritus.android.BuildConfig.VERSION_NAME
        if (!UpdateNotes.canRequest(from, info.versionName)) return info.notes
        val text = runCatching { app.vm.api.releaseNotes(from, info.versionName) }.getOrNull()
        return UpdateNotes.message(ctx.getString(R.string.update_whats_new), text) ?: info.notes
    }

    private fun show(info: AppUpdater.UpdateInfo) {
        if (showing) return
        showing = true
        scope.launch { showDialog(info, serverNotes(info)) }
    }

    private fun showDialog(info: AppUpdater.UpdateInfo, notes: String?) {
        val d = Dialog(ctx, ctx.getString(R.string.update_title, info.versionName), notes, buttons = listOf(
            ctx.getString(R.string.update_later) to { updater.postpone(info.versionCode); true },
            ctx.getString(R.string.update_install) to {
                // #597: скачивание идёт в фоне (WorkManager), диалог закрывается; прогресс — в плашке и уведомлении.
                startDownload(info)
                true
            },
        ), cancelable = true, scrollMessage = true)
        d.onDismiss = { showing = false }
        app.overlays.show(d)
    }
}

/** Сертификат сервера: проверка, отпечаток, при смене сертификата — «Забыть отпечаток» (правило 4). */
fun showCertDetails(app: App, server: ServerConfig) {
    val ctx = app.context
    val vm = app.vm
    val mon = vm.api.certMonitor
    val locale = localeOf(ctx)
    lateinit var d: Dialog
    d = Dialog(ctx, ctx.getString(R.string.cert_details), body = {
        for (url in listOf(server.apiUrl, server.sseUrl).distinct()) {
            val info = mon.infoForUrl(url)
            text("${ctx.getString(R.string.cert_server)}: $url", Type.Tab, MATCH) { margins(top = 8.dp) }
            when {
                mon.isCleartext(url) -> text(ctx.getString(R.string.cert_http_banner_text), Type.Preview, MATCH) { color { it.danger } }
                info == null -> text(ctx.getString(R.string.cert_not_checked), Type.Preview, MATCH)
                info.isValid -> {
                    text(ctx.getString(if (info.pinned) R.string.cert_pinned_valid else R.string.cert_valid), Type.Preview, MATCH) { color { it.link } }
                    if (info.pinned) text("${ctx.getString(R.string.cert_fingerprint)}: ${info.fingerprintSha256}", Type.Caption, MATCH) { color { it.muted } }
                }
                else -> {
                    for (p in info.problems) text("• " + ctx.getString(problemLabel(p)), Type.Preview, MATCH) { color { it.danger } }
                    text("${ctx.getString(R.string.cert_subject)}: ${info.subject}", Type.Caption, MATCH) { color { it.muted } }
                    text("${ctx.getString(R.string.cert_issuer)}: ${info.issuer}", Type.Caption, MATCH) { color { it.muted } }
                    text("${ctx.getString(R.string.cert_valid_until)}: ${formatFullDateTime(java.time.Instant.ofEpochMilli(info.notAfterEpochMs).toString(), locale)}", Type.Caption, MATCH) { color { it.muted } }
                    text("${ctx.getString(R.string.cert_fingerprint)}: ${info.fingerprintSha256}", Type.Caption, MATCH) { color { it.muted } }
                    if (CertMonitor.Problem.PIN_MISMATCH in info.problems) {
                        text(ctx.getString(R.string.cert_pin_mismatch_hint), Type.Caption, MATCH) { color { it.danger } }
                        text(ctx.getString(R.string.cert_forget_pin), Type.Tab) {
                            color { it.link }; margins(top = 6.dp)
                            setOnClickListener { mon.forgetPin(url); app.scope.launch { vm.probeServer(url) }; d.dismiss() }
                        }
                    }
                }
            }
        }
    }, buttons = listOf(
        ctx.getString(R.string.cert_recheck) to {
            app.scope.launch { vm.probeServer(server.apiUrl); if (server.sseUrl != server.apiUrl) vm.probeServer(server.sseUrl) }
            true
        },
        ctx.getString(R.string.common_close) to { true },
    ))
    app.overlays.show(d)
}

private fun problemLabel(p: CertMonitor.Problem): Int = when (p) {
    CertMonitor.Problem.SELF_SIGNED -> R.string.cert_problem_self_signed
    CertMonitor.Problem.UNTRUSTED -> R.string.cert_problem_untrusted
    CertMonitor.Problem.EXPIRED -> R.string.cert_problem_expired
    CertMonitor.Problem.NOT_YET_VALID -> R.string.cert_problem_not_yet_valid
    CertMonitor.Problem.HOSTNAME_MISMATCH -> R.string.cert_problem_hostname
    CertMonitor.Problem.PIN_MISMATCH -> R.string.cert_problem_pin_mismatch
    CertMonitor.Problem.OTHER -> R.string.cert_problem_other
}

/**
 * Уведомления — единственное разрешение, которое спрашиваем без действия пользователя
 * (ROADMAP 3.1): один раз после входа, с пояснением. Дальше — из настроек.
 */
fun maybeAskNotifications(app: App) {
    if (Build.VERSION.SDK_INT < 33) return
    val ctx = app.context
    val prefs = ctx.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
    if (AppPermissions.has(ctx, Manifest.permission.POST_NOTIFICATIONS) || prefs.getBoolean("notif_perm_asked", false)) return
    prefs.edit().putBoolean("notif_perm_asked", true).apply()
    app.overlays.show(Dialog(ctx, ctx.getString(R.string.perm_notifications_title), ctx.getString(R.string.perm_notifications_ask), buttons = listOf(
        ctx.getString(R.string.perm_not_now) to { true },
        ctx.getString(R.string.perm_allow) to { app.launch(ActivityResultContracts.RequestPermission(), Manifest.permission.POST_NOTIFICATIONS) {}; true },
    )))
}

/**
 * #468: при первом звонке (исходящем или входящем в открытом приложении) — уведомления (13+), затем один раз
 * право показывать входящий поверх блокировки (14+, ссылка в системные настройки). По одному диалогу за раз.
 */
fun maybeAskCallPermissions(app: App) {
    val ctx = app.context
    val prefs = ctx.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
    val needNotif = Build.VERSION.SDK_INT >= 33 && !AppPermissions.has(ctx, Manifest.permission.POST_NOTIFICATIONS) &&
        !prefs.getBoolean("notif_perm_asked", false)
    if (needNotif) { maybeAskNotifications(app); return }
    if (Build.VERSION.SDK_INT < 34 || AppPermissions.canUseFullScreenIntent(ctx) || prefs.getBoolean("fsi_asked", false)) return
    prefs.edit().putBoolean("fsi_asked", true).apply()
    app.overlays.show(Dialog(ctx, ctx.getString(R.string.perm_fsi_title), ctx.getString(R.string.perm_fsi_ask), buttons = listOf(
        ctx.getString(R.string.perm_not_now) to { true },
        ctx.getString(R.string.perm_open_settings) to { AppPermissions.openFullScreenIntentSettings(ctx); true },
    )))
}
