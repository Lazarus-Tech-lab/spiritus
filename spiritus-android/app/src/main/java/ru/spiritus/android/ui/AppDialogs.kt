package ru.spiritus.android.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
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
import ru.spiritus.android.data.AppUpdater
import ru.spiritus.android.data.CertMonitor
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.widgets.errorLine
import ru.spiritus.android.ui.widgets.setOrHide
import ru.spiritus.android.ui.widgets.startForResult
import java.io.File
import java.time.Instant

/* Диалоги уровня приложения: обновление, сертификат, разрешение на уведомления. */

/**
 * Обновление приложения (релизы GitHub, см. [AppUpdater]). Авто-проверка — при возврате в приложение,
 * но не чаще раза в 6 часов; ручная (#127) — из настроек: игнорирует «Позже» и интервал.
 */
class AppUpdateController(private val context: Context, private val overlays: OverlayHost) {
    private val app = context.applicationContext
    private val updater = AppUpdater(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var downloaded: File? = null
    private var dialog: Dialog? = null

    /**
     * «Обновлений нет» и «не удалось проверить» — разные тосты: молчание было бы
     * неотличимо от «всё актуально» (#127).
     */
    fun requestManualCheck() {
        scope.launch {
            when (val result = updater.checkDetailed(respectPostpone = false)) {
                is AppUpdater.CheckResult.Update -> show(result.info)
                AppUpdater.CheckResult.UpToDate -> toast(R.string.update_none)
                AppUpdater.CheckResult.Failed -> toast(R.string.update_check_failed)
            }
        }
    }

    fun onResume() {
        if (dialog == null && updater.shouldAutoCheck()) scope.launch { updater.check()?.let { show(it) } }
        // Вернулись из настроек «Установка неизвестных приложений» — продолжаем установку.
        val apk = downloaded
        if (apk != null && updater.canInstall()) {
            downloaded = null
            updater.install(apk)
        }
    }

    private fun toast(res: Int) = Toast.makeText(app, app.getString(res), Toast.LENGTH_SHORT).show()

    private fun show(info: AppUpdater.UpdateInfo) {
        if (dialog != null) return
        lateinit var bar: ProgressBar
        lateinit var error: TextView
        var busy = false
        val d = Dialog(
            context, context.getString(R.string.update_title, info.versionName), context.getString(R.string.update_text),
            body = {
                info.notes?.let { notes ->
                    text(notes, Type.Subtitle, MATCH) { color { it.muted }; maxLines = 14; margins(bottom = 8.dp) }
                }
                bar = add(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal), MATCH, 6.dp) {
                    max = 1000
                    visible = false
                    themed { p -> progressTintList = android.content.res.ColorStateList.valueOf(p.accent) }
                }
                error = errorLine()
            },
            buttons = listOf(
                context.getString(R.string.update_later) to {
                    if (!busy) updater.postpone(info.versionCode)
                    !busy
                },
                context.getString(R.string.update_install) to {
                    if (!busy) {
                        busy = true
                        error.setOrHide(null)
                        bar.progress = 0
                        bar.visible = true
                        scope.launch {
                            try {
                                val apk = updater.download(info) { p -> bar.post { bar.progress = (p * 1000).toInt() } }
                                if (updater.canInstall()) updater.install(apk)
                                else { downloaded = apk; updater.openInstallPermissionSettings() }
                            } catch (e: Exception) {
                                error.setOrHide(context.getString(R.string.update_failed, e.message ?: e.javaClass.simpleName))
                            } finally {
                                busy = false
                                bar.visible = false
                            }
                        }
                    }
                    false
                },
            ),
        )
        d.onDismiss = { dialog = null }
        dialog = d
        overlays.show(d)
    }
}

/** Подробности о сертификате текущего сервера. */
fun showCertDialog(context: Context, vm: MainViewModel, overlays: OverlayHost, scope: CoroutineScope) {
    val server = vm.currentServer.value ?: return
    val monitor = vm.api.certMonitor
    val locale = localeOf(context)
    lateinit var column: LinearLayout
    fun s(id: Int) = context.getString(id)
    fun date(ms: Long) = formatFullDateTime(Instant.ofEpochMilli(ms).toString(), locale)
    fun line(t: String, type: Type = Type.Subtitle, danger: Boolean = false, accent: Boolean = false) =
        column.text(t, type, MATCH) {
            color { if (danger) it.danger else if (accent) it.link else it.text }
            margins(bottom = 6.dp)
            setTextIsSelectable(true)
        }
    fun render() {
        column.removeAllViews()
        for (url in listOf(server.apiUrl, server.sseUrl).distinct()) {
            val info = monitor.infoForUrl(url)
            line("${s(R.string.cert_server)}: $url", Type.Strong)
            when {
                monitor.isCleartext(url) -> line(s(R.string.cert_http_banner_text), Type.Preview, danger = true)
                info == null -> line(s(R.string.cert_not_checked), Type.Preview)
                info.isValid -> {
                    line(s(if (info.pinned) R.string.cert_pinned_valid else R.string.cert_valid), Type.Preview, accent = true)
                    if (info.pinned) line("${s(R.string.cert_fingerprint)}: ${info.fingerprintSha256}")
                }
                else -> {
                    for (p in info.problems) line("• " + s(certProblemLabel(p)), Type.Preview, danger = true)
                    line("${s(R.string.cert_subject)}: ${info.subject}")
                    line("${s(R.string.cert_issuer)}: ${info.issuer}")
                    line("${s(R.string.cert_valid_from)}: ${date(info.notBeforeEpochMs)}")
                    line("${s(R.string.cert_valid_until)}: ${date(info.notAfterEpochMs)}")
                    line("${s(R.string.cert_fingerprint)}: ${info.fingerprintSha256}")
                    if (CertMonitor.Problem.PIN_MISMATCH in info.problems) {
                        line(s(R.string.cert_pin_mismatch_hint), danger = true)
                        column.text(s(R.string.cert_forget_pin), Type.Tab) {
                            color { it.link }
                            pad(0, 12.dp)
                            clickable(12f.dp) {
                                monitor.forgetPin(url)
                                scope.launch { vm.probeServer(url); render() }
                            }
                        }
                    }
                }
            }
        }
    }
    overlays.show(Dialog(context, s(R.string.cert_details), body = { column = vbox(); render() }, buttons = listOf(
        s(R.string.cert_recheck) to {
            scope.launch {
                vm.probeServer(server.apiUrl)
                if (server.sseUrl != server.apiUrl) vm.probeServer(server.sseUrl)
                render()
            }
            false
        },
        s(R.string.common_close) to { true },
    )))
}

private fun certProblemLabel(p: CertMonitor.Problem): Int = when (p) {
    CertMonitor.Problem.SELF_SIGNED -> R.string.cert_problem_self_signed
    CertMonitor.Problem.UNTRUSTED -> R.string.cert_problem_untrusted
    CertMonitor.Problem.EXPIRED -> R.string.cert_problem_expired
    CertMonitor.Problem.NOT_YET_VALID -> R.string.cert_problem_not_yet_valid
    CertMonitor.Problem.HOSTNAME_MISMATCH -> R.string.cert_problem_hostname
    CertMonitor.Problem.PIN_MISMATCH -> R.string.cert_problem_pin_mismatch
    CertMonitor.Problem.OTHER -> R.string.cert_problem_other
}

private const val KEY_NOTIF_ASKED = "notif_perm_asked"

/**
 * Уведомления — единственное разрешение, которое спрашиваем без действия пользователя
 * (ROADMAP 3.1): один раз после входа, с пояснением. Дальше — из настроек.
 */
fun askNotificationPermissionOnce(context: Context, overlays: OverlayHost) {
    if (Build.VERSION.SDK_INT < 33) return
    val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
    if (AppPermissions.has(context, Manifest.permission.POST_NOTIFICATIONS) || prefs.getBoolean(KEY_NOTIF_ASKED, false)) return
    prefs.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
    overlays.show(Dialog(context, context.getString(R.string.perm_notifications_title), context.getString(R.string.perm_notifications_ask), buttons = listOf(
        context.getString(R.string.perm_not_now) to { true },
        context.getString(R.string.perm_allow) to {
            context.startForResult(ActivityResultContracts.RequestPermission(), Manifest.permission.POST_NOTIFICATIONS) {}
            true
        },
    )))
}
