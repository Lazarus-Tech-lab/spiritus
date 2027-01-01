package ru.spiritus.android.ui.settings

import android.content.Intent
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.CacheCleaner
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.cache.CacheUsageReader
import ru.spiritus.android.core.cache.ChatCache
import ru.spiritus.android.core.cache.StorageBreakdown
import ru.spiritus.android.core.cache.StorageStats
import ru.spiritus.android.push.UnifiedPush
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.isIgnoringBatteryOptimizations
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.openBatteryOptimizationSettings
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow
import java.io.File

/** «Уведомления»: фоновое соединение, ограничение батареи, типы чатов, текст в шторке, UnifiedPush (#11). */
class NotificationSettingsScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.Notifications
    override val titleRes: Int get() = R.string.notif_settings_title
    private var values = List(5) { true }
    private var push = false
    private var releaseOptOut = false
    private var pushState = 0
    private var distributors: List<Pair<String, String>> = emptyList()

    override fun onShown() {
        combine(vm.daemonEnabled, vm.settings.notifDm, vm.settings.notifGroup, vm.settings.notifChannel, vm.settings.notifShowText) { a, b, c, d, e -> listOf(a, b, c, d, e) }
            .watch { values = it; rebuild() }
        combine(vm.settings.pushEnabled, vm.settings.pushEndpointUrl, vm.settings.pushRegistrationId) { e, u, r -> Triple(e, u, r) }.watch { (e, u, r) ->
            push = e; pushState = if (r != null) 2 else if (u != null) 1 else 0; rebuild()
        }
        launch { runCatching { vm.api.userNotificationSettings() }.onSuccess { releaseOptOut = it.releaseNotesOptOut; rebuild() } }
        launch { distributors = withContext(Dispatchers.IO) { UnifiedPush.findDistributors(context) }; rebuild() }
    }

    override fun content(col: LinearLayout) {
        col.settingsGroup(null) {
            switchRow(string(R.string.settings_notifications_daemon), string(R.string.settings_notifications_daemon_desc), values[0]) { if (it != vm.daemonEnabled.value) vm.setDaemonEnabled(it) }
            if (values[0] && !isIgnoringBatteryOptimizations(context)) {
                text(string(R.string.notif_battery_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 4.dp, 18.dp, 4.dp) }
                settingsRow(string(R.string.perm_battery_open)) { openBatteryOptimizationSettings(context) }
            }
        }
        col.settingsGroup(null) {
            switchRow(string(R.string.notif_dm), checked = values[1]) { v -> launch { vm.settings.setNotifDm(v) } }
            switchRow(string(R.string.notif_group), checked = values[2]) { v -> launch { vm.settings.setNotifGroup(v) } }
            switchRow(string(R.string.notif_channel), checked = values[3]) { v -> launch { vm.settings.setNotifChannel(v) } }
            switchRow(string(R.string.notif_show_text), checked = values[4]) { v -> launch { vm.settings.setNotifShowText(v) } }
        }
        // #697: заметки «Что нового» от @spiritus (включено = не отписан).
        col.settingsGroup(null) {
            switchRow(string(R.string.notif_release_notes), string(R.string.notif_release_notes_desc), !releaseOptOut) { on ->
                val prev = releaseOptOut
                releaseOptOut = !on
                launch {
                    runCatching { vm.api.setReleaseNotesOptOut(!on) }.onFailure {
                        releaseOptOut = prev
                        Toast.makeText(context, R.string.notif_release_notes_failed, Toast.LENGTH_LONG).show()
                        rebuild()
                    }
                }
            }
        }
        // #11: UnifiedPush — пуш без вечного демона (без Google).
        col.settingsGroup(string(R.string.push_settings_title)) {
            switchRow(string(R.string.push_settings_title), string(R.string.push_settings_desc), push) { v ->
                launch {
                    vm.settings.setPushEnabled(v)
                    if (v) vm.settings.pushDistributor.first()?.let { register(it) }
                    else {
                        vm.settings.pushRegistrationId.first()?.let { runCatching { vm.api.deletePushRegistration(it) } }
                        vm.settings.clearPush()
                    }
                }
            }
            if (push) {
                text(string(when (pushState) { 2 -> R.string.push_status_registered; 1 -> R.string.push_status_pending; else -> R.string.push_status_none }), Type.Preview, MATCH) {
                    pad(18.dp, 4.dp, 18.dp, 4.dp)
                }
                if (distributors.isEmpty()) text(string(R.string.push_distributor_none), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 4.dp, 18.dp, 8.dp) }
                else for ((label, pkg) in distributors.take(6)) settingsRow(label, string(R.string.push_distributor_select)) {
                    launch { vm.settings.setPushDistributor(pkg) }
                    register(pkg)
                }
            }
        }
    }

    private fun register(pkg: String) = launch {
        val endpointId = vm.settings.ensurePushEndpointId()
        runCatching {
            context.startActivity(UnifiedPush.buildRegisterIntent(pkg, endpointId, context.packageName, UnifiedPush.APP_NAME_FALLBACK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, R.string.push_register_failed, Toast.LENGTH_LONG).show() }
    }
}

/** «Данные и память» (#24, #100): размер кэша по типам и чатам, автоочистка, ручная очистка. */
class DataStorageScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.DataStorage
    override val titleRes: Int get() = R.string.data_title
    private var stats: StorageBreakdown? = null
    private var days = 0

    override fun onShown() {
        vm.settings.mediaAutoCleanDays.watch { days = it; rebuild() }
        refresh()
    }

    private fun refresh() = launch {
        stats = withContext(Dispatchers.IO) { CacheUsageReader.compute(context, vm.selfUser.value?.id) }
        rebuild()
    }

    override fun content(col: LinearLayout) {
        val s = stats
        col.settingsGroup(string(R.string.data_cache_size)) {
            text(s?.let { formatFileSize(it.total) } ?: "…", Type.Screen, MATCH) { pad(18.dp, 4.dp, 18.dp, 2.dp) }
            text(string(R.string.data_storage_note), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 2.dp, 18.dp, 10.dp) }
        }
        if (s != null && s.byType.isNotEmpty()) col.settingsGroup(string(R.string.data_breakdown)) {
            for (t in listOf(StorageStats.TYPE_IMAGES, StorageStats.TYPE_VIDEO, StorageStats.TYPE_STICKERS, StorageStats.TYPE_OTHER)) {
                val size = s.byType[t] ?: continue
                settingsRow(string(typeLabel(t)), formatFileSize(size), onClick = null)
            }
        }
        if (s != null && (s.byChat.isNotEmpty() || s.other > 0)) col.settingsGroup(string(R.string.data_by_chat)) {
            for (u in s.byChat.take(12)) settingsRow(u.title.ifBlank { string(R.string.chat_attachment) }, formatFileSize(u.size), onClick = null)
            if (s.other > 0 || s.byChat.size > 12) settingsRow(string(R.string.data_by_chat_other), formatFileSize(s.other + s.byChat.drop(12).sumOf { it.size }), onClick = null)
        }
        col.settingsGroup(string(R.string.data_auto_clean)) {
            text(string(R.string.data_auto_clean_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 0, 18.dp, 4.dp) }
            for (d in listOf(0, 7, 30, 90)) radio(if (d == 0) string(R.string.data_days_off) else string(R.string.data_days_fmt, d), d == days) {
                launch { vm.settings.setMediaAutoCleanDays(d) }
            }
        }
        col.settingsGroup(null) {
            settingsRow(string(R.string.data_clean_old)) {
                launch {
                    val removed = withContext(Dispatchers.IO) { CacheCleaner.autoClean(context, vm.settings, force = true) }
                    app.toast(context.getString(if (removed > 0) R.string.data_cleaned_old_n else R.string.data_cleaned_old, removed))
                    refresh()
                }
            }
            settingsRow(string(R.string.data_clear_cache), danger = true) {
                launch {
                    withContext(Dispatchers.IO) {
                        clearDirectory(context.cacheDir)
                        clearDirectory(AttachmentCache.dir(context))
                        ChatCache.clear(context)
                    }
                    app.toast(string(R.string.data_cache_cleared))
                    refresh()
                }
            }
        }
    }

    private fun typeLabel(t: String) = when (t) {
        StorageStats.TYPE_STICKERS -> R.string.data_type_stickers
        StorageStats.TYPE_VIDEO -> R.string.data_type_video
        StorageStats.TYPE_IMAGES -> R.string.data_type_images
        else -> R.string.data_type_other
    }

    private fun clearDirectory(dir: File) {
        dir.listFiles()?.forEach { child -> if (child.isDirectory) clearDirectory(child); runCatching { child.delete() } }
    }
}

/** «Автозагрузка» (#24): что грузить само по Wi-Fi и по мобильной сети + лимит размера файла. */
class AutoDownloadScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.AutoDownload
    override val titleRes: Int get() = R.string.autodl_title
    private var config = AutoDownloadConfig.DEFAULT

    override fun onShown() { vm.settings.autoDownload.watch { config = it; rebuild() } }

    private fun update(f: (AutoDownloadConfig) -> AutoDownloadConfig) = launch { vm.settings.setAutoDownload(f(config)) }

    override fun content(col: LinearLayout) {
        col.text(string(R.string.autodl_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(8.dp, 0, 8.dp, 4.dp); gravity = Gravity.START }
        for ((wifi, title, hint) in listOf(Triple(true, R.string.autodl_wifi, R.string.autodl_wifi_hint), Triple(false, R.string.autodl_mobile, R.string.autodl_mobile_hint))) {
            col.settingsGroup(string(title)) {
                text(string(hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 0, 18.dp, 4.dp) }
                val enabled = if (wifi) config.wifi else config.mobile
                for ((kind, label) in listOf(MediaKind.PHOTO to R.string.autodl_photo, MediaKind.VIDEO to R.string.autodl_video, MediaKind.FILE to R.string.autodl_file)) {
                    switchRow(string(label), checked = kind in enabled) { on -> update { it.withEnabled(wifi, kind, on) } }
                }
            }
        }
        col.settingsGroup(string(R.string.autodl_limit)) {
            text(string(R.string.autodl_limit_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 0, 18.dp, 4.dp) }
            for (mb in AutoDownloadConfig.LIMIT_CHOICES_MB) radio(if (mb == 0) string(R.string.autodl_limit_none) else string(R.string.autodl_limit_fmt, mb), config.limitMb == mb) {
                update { it.copy(limitMb = mb) }
            }
        }
    }
}

