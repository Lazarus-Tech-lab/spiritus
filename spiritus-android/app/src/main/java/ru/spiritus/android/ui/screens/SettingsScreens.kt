package ru.spiritus.android.ui.screens

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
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
import ru.spiritus.android.data.ChatFolderResponse
import ru.spiritus.android.data.SessionResponse
import ru.spiritus.android.push.UnifiedPush
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.formatFullDateTime
import ru.spiritus.android.ui.home.themeModeLabel
import ru.spiritus.android.ui.isIgnoringBatteryOptimizations
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Palettes
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.layoutGravity
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.openBatteryOptimizationSettings
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.ThemePrefs
import ru.spiritus.android.ui.theme.VimSchemes
import ru.spiritus.android.ui.widgets.ChipRow
import ru.spiritus.android.ui.widgets.FlowLayout
import ru.spiritus.android.ui.widgets.RowsAdapter
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.avatarColor
import ru.spiritus.android.ui.widgets.errorLine
import ru.spiritus.android.ui.widgets.labeledField
import ru.spiritus.android.ui.widgets.list
import ru.spiritus.android.ui.widgets.onResumed
import ru.spiritus.android.ui.widgets.page
import ru.spiritus.android.ui.widgets.requestPermissions
import ru.spiritus.android.ui.widgets.setOrHide
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsPage
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow
import java.io.File

private fun LinearLayout.note(s: CharSequence): TextView = text(s, Type.Subtitle, MATCH) {
    color { it.muted }
    pad(18.dp, 4.dp, 18.dp, 8.dp)
}

private fun LinearLayout.wideButton(label: CharSequence, filled: Boolean = false, onClick: () -> Unit): TextView =
    button(label, filled, onClick).apply { layoutParams = LinearLayout.LayoutParams(MATCH, WRAP) }

private fun LinearLayout.radioRow(label: CharSequence, checked: Boolean, onClick: () -> Unit): android.widget.RadioButton {
    lateinit var rb: android.widget.RadioButton
    hbox {
        minimumHeight = 48.dp
        pad(12.dp, 0, 18.dp, 0)
        rb = add(android.widget.RadioButton(context), WRAP, WRAP) {
            isChecked = checked
            isClickable = false
            themed { p -> buttonTintList = android.content.res.ColorStateList.valueOf(p.accent) }
        }
        text(label, Type.Body) { weight = 1f; margins(start = 8.dp) }
        clickable { onClick() }
    }
    return rb
}

// ---------------- Уведомления ----------------

class NotificationsScreen : AppScreen() {
    override val dest: Dest get() = Dest.Notifications
    private lateinit var battery: View
    private lateinit var push: LinearLayout
    private var distributors: List<Pair<String, String>> = emptyList()

    override fun build(): View = settingsPage(string(R.string.notif_settings_title)) {
        settingsGroup(null) {
            val daemon = switchRow(string(R.string.settings_notifications_daemon), string(R.string.settings_notifications_daemon_desc), vm.daemonEnabled.value) { v ->
                if (v != vm.daemonEnabled.value) vm.setDaemonEnabled(v)
            }
            vm.daemonEnabled.watch { daemon.isChecked = it; renderBattery() }
        }
        // Мягкая подсказка вместо запроса при первом запуске (ROADMAP 3.2).
        battery = settingsGroup(null) {
            note(string(R.string.notif_battery_hint))
            settingsRow(string(R.string.perm_battery_open)) { openBatteryOptimizationSettings(context) }
        }
        settingsGroup(null) {
            val s = vm.settings
            bound(string(R.string.notif_dm), s.notifDm) { s.setNotifDm(it) }
            bound(string(R.string.notif_group), s.notifGroup) { s.setNotifGroup(it) }
            bound(string(R.string.notif_channel), s.notifChannel) { s.setNotifChannel(it) }
            bound(string(R.string.notif_show_text), s.notifShowText) { s.setNotifShowText(it) }
        }
        settingsGroup(null) {
            val sw = switchRow(string(R.string.push_settings_title), string(R.string.push_settings_desc), false) { v ->
                launch { if (v != vm.settings.pushEnabled.first()) togglePush(v) }
            }
            push = vbox()
            combine(vm.settings.pushEnabled, vm.settings.pushEndpointUrl, vm.settings.pushRegistrationId) { on, url, id -> Triple(on, url, id) }
                .watch { (on, url, id) -> sw.isChecked = on; renderPush(on, url, id) }
        }
        renderBattery()
        onResumed { renderBattery() }
    }

    private fun LinearLayout.bound(label: String, flow: kotlinx.coroutines.flow.Flow<Boolean>, set: suspend (Boolean) -> Unit) {
        var known: Boolean? = null
        val sw = switchRow(label, checked = true) { v -> if (known != null && v != known) launch { set(v) } }
        flow.watch { known = it; sw.isChecked = it }
    }

    private fun renderBattery() {
        if (::battery.isInitialized) battery.visible = vm.daemonEnabled.value && !isIgnoringBatteryOptimizations(context)
    }

    // Пуш через UnifiedPush-дистрибьютора (#11); демон SSE остаётся страховкой.
    private suspend fun togglePush(on: Boolean) {
        vm.settings.setPushEnabled(on)
        if (on) vm.settings.pushDistributor.first()?.let { register(it) }
        else {
            vm.settings.pushRegistrationId.first()?.let { runCatching { vm.api.deletePushRegistration(it) } }
            vm.settings.clearPush()
        }
    }

    private suspend fun renderPush(on: Boolean, endpoint: String?, registration: String?) {
        push.removeAllViews()
        if (!on) return
        // queryIntentActivities синхронный — вне главного потока.
        distributors = withContext(Dispatchers.IO) { UnifiedPush.findDistributors(context) }
        push.removeAllViews()
        push.note(string(when {
            registration != null -> R.string.push_status_registered
            endpoint != null -> R.string.push_status_pending
            else -> R.string.push_status_none
        }))
        if (distributors.isEmpty()) { push.note(string(R.string.push_distributor_none)); return }
        push.note(string(R.string.push_distributor_select))
        for ((label, pkg) in distributors.take(6)) push.settingsRow(label) {
            launch { vm.settings.setPushDistributor(pkg); register(pkg) }
        }
    }

    private suspend fun register(pkg: String) {
        val endpointId = vm.settings.ensurePushEndpointId()
        runCatching {
            context.startActivity(UnifiedPush.buildRegisterIntent(pkg, endpointId, context.packageName, UnifiedPush.APP_NAME_FALLBACK)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, R.string.push_register_failed, Toast.LENGTH_LONG).show() }
    }
}

// ---------------- Данные и память ----------------

class DataStorageScreen : AppScreen() {
    override val dest: Dest get() = Dest.DataStorage
    private lateinit var total: ru.spiritus.android.ui.widgets.SettingsRowView
    private lateinit var byType: LinearLayout
    private lateinit var byChat: LinearLayout

    override fun build(): View = settingsPage(string(R.string.data_title)) {
        settingsGroup(null) {
            total = settingsRow(string(R.string.data_cache_size), "…", string(R.string.data_storage_note), onClick = null)
            settingsRow(string(R.string.autodl_title)) { open(Dest.AutoDownload) }
        }
        byType = settingsGroup(string(R.string.data_breakdown)) {}
        byChat = settingsGroup(string(R.string.data_by_chat)) {}
        byType.visible = false
        byChat.visible = false
        settingsGroup(string(R.string.data_auto_clean)) {
            note(string(R.string.data_auto_clean_hint))
            val chips = add(ChipRow(context, DAYS.map { if (it == 0) string(R.string.data_days_off) else string(R.string.data_days_fmt, it) }, 0) { i ->
                launch { vm.settings.setMediaAutoCleanDays(DAYS[i]) }
            }) { margins(start = 16.dp, top = 4.dp, end = 16.dp) }
            val clean = settingsRow(string(R.string.data_clean_old)) { cleanOld() }
            vm.settings.mediaAutoCleanDays.watch { d ->
                chips.selected = DAYS.indexOf(d).coerceAtLeast(0)
                clean.view.isEnabled = d > 0
                clean.view.alpha = if (d > 0) 1f else 0.5f
            }
        }
        wideButton(string(R.string.data_clear_cache)) { clearAll() }
        reload()
    }

    private fun reload() = launch { render(CacheUsageReader.compute(context, vm.selfUser.value?.id)) }

    private fun render(d: StorageBreakdown) {
        total.setValue(formatFileSize(d.total))
        fun reset(g: LinearLayout) { while (g.childCount > 1) g.removeViewAt(1) }
        reset(byType)
        for (bucket in listOf(StorageStats.TYPE_STICKERS, StorageStats.TYPE_VIDEO, StorageStats.TYPE_IMAGES, StorageStats.TYPE_OTHER)) {
            val size = d.byType[bucket] ?: continue
            byType.settingsRow(string(bucketLabel(bucket)), formatFileSize(size), onClick = null)
        }
        byType.visible = byType.childCount > 1
        reset(byChat)
        for (u in d.byChat.take(12)) byChat.settingsRow(u.title.ifBlank { string(R.string.chat_attachment) }, formatFileSize(u.size), onClick = null)
        // Остаток: файлы вне чатов и чаты за пределами первых двенадцати.
        val rest = d.other + d.byChat.drop(12).sumOf { it.size }
        if (rest > 0) byChat.settingsRow(string(R.string.data_by_chat_other), formatFileSize(rest), onClick = null)
        byChat.visible = byChat.childCount > 1
    }

    private fun bucketLabel(b: String) = when (b) {
        StorageStats.TYPE_STICKERS -> R.string.data_type_stickers
        StorageStats.TYPE_VIDEO -> R.string.data_type_video
        StorageStats.TYPE_IMAGES -> R.string.data_type_images
        else -> R.string.data_type_other
    }

    private fun cleanOld() = launch {
        val removed = withContext(Dispatchers.IO) { CacheCleaner.autoClean(context, vm.settings, force = true) }
        reload()
        app.toast(if (removed > 0) string(R.string.data_cleaned_old_n, removed) else string(R.string.data_cleaned_old))
    }

    private fun clearAll() = launch {
        withContext(Dispatchers.IO) {
            clearDirectory(context.cacheDir)
            clearDirectory(AttachmentCache.dir(context))
            ChatCache.clear(context)
        }
        reload()
        app.toast(string(R.string.data_cache_cleared))
    }

    private fun clearDirectory(dir: File) {
        dir.listFiles()?.forEach { if (it.isDirectory) clearDirectory(it); it.delete() }
    }

    private companion object { val DAYS = listOf(0, 7, 30, 90) }
}

// ---------------- Автозагрузка (#24) ----------------

class AutoDownloadScreen : AppScreen() {
    override val dest: Dest get() = Dest.AutoDownload
    private var config: AutoDownloadConfig? = null

    override fun build(): View = settingsPage(string(R.string.autodl_title)) {
        val switches = ArrayList<Triple<Boolean, MediaKind, CompoundButton>>()
        for (wifi in listOf(true, false)) settingsGroup(string(if (wifi) R.string.autodl_wifi else R.string.autodl_mobile)) {
            note(string(if (wifi) R.string.autodl_wifi_hint else R.string.autodl_mobile_hint))
            for ((kind, label) in listOf(MediaKind.PHOTO to R.string.autodl_photo, MediaKind.VIDEO to R.string.autodl_video, MediaKind.FILE to R.string.autodl_file)) {
                val sw = switchRow(string(label), checked = false) { on ->
                    val c = config ?: return@switchRow
                    if ((kind in if (wifi) c.wifi else c.mobile) != on) update { it.withEnabled(wifi, kind, on) }
                }
                switches += Triple(wifi, kind, sw)
            }
        }
        lateinit var chips: ChipRow
        settingsGroup(string(R.string.autodl_limit)) {
            note(string(R.string.autodl_limit_hint))
            chips = add(ChipRow(context, AutoDownloadConfig.LIMIT_CHOICES_MB.map {
                if (it == 0) string(R.string.autodl_limit_none) else string(R.string.autodl_limit_fmt, it)
            }, 0) { i -> update { it.copy(limitMb = AutoDownloadConfig.LIMIT_CHOICES_MB[i]) } }) { margins(start = 16.dp, top = 4.dp, end = 16.dp) }
        }
        note(string(R.string.autodl_hint))
        vm.settings.autoDownload.watch { c ->
            config = c
            for ((wifi, kind, sw) in switches) sw.isChecked = kind in if (wifi) c.wifi else c.mobile
            chips.selected = AutoDownloadConfig.LIMIT_CHOICES_MB.indexOf(c.limitMb)
        }
    }

    private fun update(t: (AutoDownloadConfig) -> AutoDownloadConfig) {
        val next = t(config ?: return)
        config = next
        launch { vm.settings.setAutoDownload(next) }
    }
}

// ---------------- Разрешения ----------------

class PermissionsScreen : AppScreen() {
    override val dest: Dest get() = Dest.Permissions
    private lateinit var column: LinearLayout

    override fun build(): View = settingsPage(string(R.string.settings_permissions)) {
        note(string(R.string.perm_screen_hint))
        column = vbox()
        onResumed { render() }
        vm.daemonEnabled.watch { render() }
    }

    private fun render() {
        column.removeAllViews()
        val notif = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        column.settingsGroup(null) {
            row(R.drawable.ic_bell, R.string.perm_notifications_title, R.string.perm_notifications_desc, notif.all { AppPermissions.has(context, it) }) {
                ask(notif, R.string.perm_notifications_denied)
            }
            row(R.drawable.ic_mic, R.string.perm_microphone_title, R.string.perm_microphone_desc, AppPermissions.has(context, Manifest.permission.RECORD_AUDIO)) {
                ask(arrayOf(Manifest.permission.RECORD_AUDIO), R.string.perm_mic_denied)
            }
            row(R.drawable.ic_camera, R.string.perm_camera_title, R.string.perm_camera_desc, AppPermissions.has(context, Manifest.permission.CAMERA)) {
                ask(arrayOf(Manifest.permission.CAMERA), R.string.perm_camera_denied)
            }
            row(R.drawable.ic_image, R.string.perm_media_title, R.string.perm_media_desc, AppPermissions.hasAnyMedia(context)) {
                context.requestPermissions(app.overlays, AppPermissions.media(), R.string.perm_media_denied, { AppPermissions.hasAnyMedia(it) }) { render() }
            }
            // Батарея — только если включено фоновое подключение (ROADMAP 3.2).
            if (vm.daemonEnabled.value) row(R.drawable.ic_flash, R.string.perm_battery_title, R.string.perm_battery_desc,
                isIgnoringBatteryOptimizations(context), R.string.perm_battery_open) { openBatteryOptimizationSettings(context) }
        }
    }

    private fun ask(p: Array<String>, denied: Int) = context.requestPermissions(app.overlays, p, denied) { render() }

    private fun LinearLayout.row(iconRes: Int, title: Int, desc: Int, granted: Boolean, action: Int = R.string.onboarding_grant, onGrant: () -> Unit) = hbox {
        pad(18.dp, 10.dp, 12.dp, 10.dp)
        icon(iconRes, 24.dp, { it.muted })
        vbox(0, WRAP) {
            weight = 1f
            margins(start = 16.dp, end = 8.dp)
            text(string(title), Type.RowTitle)
            text(string(desc), Type.Subtitle) { color { it.muted }; margins(top = 2.dp) }
        }
        if (granted) icon(R.drawable.ic_check, 24.dp, { it.accent }) { contentDescription = string(R.string.onboarding_granted) }
        else text(string(action), Type.Tab) {
            color { it.link }
            maxWidth = 120.dp
            gravity = Gravity.CENTER
            pad(12.dp, 14.dp)
            clickable(20f.dp) { onGrant() }
        }
    }
}

// ---------------- Сеансы ----------------

class SessionsScreen : AppScreen() {
    override val dest: Dest get() = Dest.Sessions
    private lateinit var state: StateFrame
    private lateinit var column: LinearLayout

    override fun build(): View {
        val content = android.widget.ScrollView(context).apply {
            clipToPadding = false
            insetsPadding(bottom = true)
            addView(context.vbox {
                pad(12.dp, 8.dp, 12.dp, 24.dp)
                column = vbox()
                wideButton(string(R.string.sessions_revoke_others)) { revokeOthers() }.margins(top = 12.dp)
                wideButton(string(R.string.profile_logout_all)) {
                    app.overlays.confirm(context, string(R.string.profile_logout_all), string(R.string.profile_logout_all_confirm),
                        string(R.string.profile_logout_all), danger = true) { launch { vm.logoutAll() } }
                }.margins(top = 12.dp)
            })
        }
        reload()
        return page(string(R.string.sessions_title), surf = true) {
            state = add(StateFrame(context, content), MATCH, 0) { weight = 1f }
        }
    }

    private fun reload(): kotlinx.coroutines.Job = launch {
        try {
            render(vm.api.sessions())
        } catch (e: Exception) {
            if (column.childCount == 0) state.error(apiErrorText(context, e)) { state.loading(); reload() }
            else app.toast(apiErrorText(context, e))
        }
    }

    private fun render(sessions: List<SessionResponse>) {
        state.content()
        column.removeAllViews()
        if (sessions.isEmpty()) { column.note(string(R.string.sessions_empty)); return }
        column.settingsGroup(null) {
            for (s in sessions.sortedByDescending { it.current }) hbox {
                pad(18.dp, 10.dp, 4.dp, 10.dp)
                vbox(0, WRAP) {
                    weight = 1f
                    text(s.deviceName?.takeIf { it.isNotBlank() } ?: string(R.string.sessions_unknown_device), Type.RowTitle)
                    if (s.current) text(string(R.string.sessions_current), Type.Section) { color { it.link }; margins(top = 2.dp) }
                    s.lastActivityAt?.let { text(string(R.string.sessions_last_activity, formatFullDateTime(it, localeOf(context))), Type.Subtitle) { color { it.muted }; margins(top = 2.dp) } }
                    s.ipAddress?.let { text(it, Type.Subtitle) { color { it.muted }; margins(top = 2.dp) } }
                }
                iconButton(R.drawable.ic_logout, string(R.string.sessions_revoke), { it.danger }) { revoke(s) }
            }
        }
    }

    private fun revoke(s: SessionResponse) = app.overlays.confirm(context, string(R.string.sessions_revoke),
        s.deviceName ?: string(R.string.sessions_unknown_device), string(R.string.sessions_revoke), danger = true) {
        launch {
            try {
                vm.api.revokeSession(s.id)
                if (s.current) vm.logout() else reload()
            } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
        }
    }

    private fun revokeOthers() = launch {
        try {
            for (s in vm.api.sessions().filter { !it.current }) runCatching { vm.api.revokeSession(s.id) }
            reload()
        } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
    }
}

// ---------------- Настройки платформы ----------------

class AdminScreen : AppScreen() {
    override val dest: Dest get() = Dest.Admin

    override fun build(): View {
        lateinit var updated: TextView
        lateinit var error: TextView
        var busy = false
        return settingsPage(string(R.string.admin_title), ime = true) {
            val field = labeledField(string(R.string.admin_max_upload), inputType = InputType.TYPE_CLASS_NUMBER, maxLength = 4, fill = { it.bg })
            note(string(R.string.admin_max_upload_hint))
            updated = note("")
            error = errorLine()
            wideButton(string(R.string.admin_save), filled = true) {
                val value = field.text.toString().toIntOrNull()
                // Диапазон совпадает с сервером (backend 1.17.0: до 4 ГБ).
                if (value == null || value !in 1..4096) { error.setOrHide(string(R.string.admin_max_upload_hint)); return@wideButton }
                if (busy) return@wideButton
                busy = true
                launch {
                    try {
                        updated.text = formatFullDateTime(vm.api.updateAdminSettings(value).updatedAt, localeOf(context))
                        error.setOrHide(null)
                        app.toast(string(R.string.redesign_settings_saved))
                    } catch (e: Exception) { error.setOrHide(apiErrorText(context, e)) } finally { busy = false }
                }
            }
            launch {
                try {
                    val s = vm.api.adminSettings()
                    field.setText(s.maxUploadSizeMb?.toString().orEmpty())
                    updated.text = formatFullDateTime(s.updatedAt, localeOf(context))
                } catch (e: Exception) { error.setOrHide(apiErrorText(context, e)) }
            }
        }
    }
}

// ---------------- Оформление и язык ----------------

class ThemePickerScreen : AppScreen() {
    override val dest: Dest get() = Dest.ThemePicker
    private lateinit var palettes: LinearLayout

    override fun build(): View = settingsPage(string(R.string.theme_title)) {
        settingsGroup(string(R.string.theme_mode_title)) {
            val radios = ThemeMode.entries.associateWith { m -> radioRow(string(themeModeLabel(m)), false) { vm.setThemeMode(m) } }
            val from = settingsRow(string(R.string.theme_schedule_dark_from), "") { pickTime(vm.nightSchedule.value.first) { vm.setNightSchedule(it, vm.nightSchedule.value.second) } }
            val to = settingsRow(string(R.string.theme_schedule_to), "") { pickTime(vm.nightSchedule.value.second) { vm.setNightSchedule(vm.nightSchedule.value.first, it) } }
            combine(vm.themeMode, vm.nightSchedule) { m, n -> m to n }.watch { (mode, night) ->
                radios.forEach { (m, rb) -> rb.isChecked = m == mode }
                from.setValue(ThemePrefs.formatMinutes(night.first)); to.setValue(ThemePrefs.formatMinutes(night.second))
                from.view.visible = mode == ThemeMode.SCHEDULE; to.view.visible = mode == ThemeMode.SCHEDULE
            }
        }
        settingsGroup(string(R.string.appearance_text_size)) {
            lateinit var percent: TextView
            lateinit var bar: SeekBar
            hbox {
                pad(18.dp, 4.dp, 18.dp, 4.dp)
                minimumHeight = 48.dp
                text("A", Type.Subtitle)
                bar = add(SeekBar(context), 0, WRAP) {
                    weight = 1f
                    max = SCALE_STEPS
                    themed { p ->
                        progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
                        thumbTintList = progressTintList
                    }
                }
                text("A", Type.Screen)
                percent = text("", Type.Subtitle, 48.dp) { gravity = Gravity.END; color { it.muted } }
            }
            // Масштаб применяется по отпусканию: пересчёт размеров под пальцем сдвигал бы сам ползунок.
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) { percent.text = "${(scaleOf(v) * 100).toInt()}%" }
                override fun onStartTrackingTouch(s: SeekBar?) = Unit
                override fun onStopTrackingTouch(s: SeekBar) = vm.setTextScale(scaleOf(s.progress))
            })
            vm.textScale.watch { bar.progress = Math.round((it - 0.85f) / 0.05f) }
        }
        palettes = settingsGroup(string(R.string.theme_palette_title)) {}
        vm.themePalette.watch { renderPalettes() }
        onDispose(Theme.onChange { renderPalettes() })
    }

    private fun renderPalettes() {
        while (palettes.childCount > 1) palettes.removeViewAt(1)
        val dark = Theme.palette.dark
        val current = vm.themePalette.value
        val options = listOf(
            ThemeIds.SPIRITUS to "Spiritus",
            ThemeIds.DYNAMIC to string(R.string.theme_dynamic),
            ThemeIds.MATERIAL to string(R.string.theme_material),
        ) + VimSchemes.map { ThemeIds.vim(it.name) to it.label }
        for ((id, label) in options) {
            val (bgColor, accent, fg) = Palettes.preview(context, id, dark)
            palettes.hbox {
                minimumHeight = 60.dp
                pad(18.dp, 6.dp, 18.dp, 6.dp)
                frame(60.dp, 44.dp) {
                    themed { p -> background = roundRect(bgColor, 10f.dp, p.line, 1.dp) }
                    text(string(R.string.theme_preview_text), Type.RowTitle) { setTextColor(fg); layoutGravity = Gravity.CENTER; themed { setTextColor(fg) } }
                    add(View(context), 12.dp, 12.dp) { background = oval(accent); layoutGravity = Gravity.BOTTOM or Gravity.END; margins(4.dp) }
                }
                text(label, Type.Body) { weight = 1f; margins(start = 16.dp) }
                if (id == current) icon(R.drawable.ic_check, 22.dp, { it.accent })
                clickable { vm.setThemePalette(id) }
            }
        }
    }

    private fun scaleOf(step: Int) = 0.85f + step * 0.05f

    private fun pickTime(initial: Int, onPicked: (Int) -> Unit) =
        TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, initial / 60, initial % 60, DateFormat.is24HourFormat(context)).show()

    private companion object { const val SCALE_STEPS = 9 }
}

class LanguagePickerScreen : AppScreen() {
    override val dest: Dest get() = Dest.LanguagePicker
    override fun build(): View = settingsPage(string(R.string.settings_language)) {
        settingsGroup(null) {
            val radios = LANGUAGES.map { id -> radioRow(string(languageLabelRes(id)), false) { vm.setLanguage(id) } }
            vm.language.watch { cur -> radios.forEachIndexed { i, rb -> rb.isChecked = LANGUAGES[i] == cur } }
        }
    }
}

// ---------------- Папки ----------------

fun parseFolderColor(raw: String?): Int? {
    if (raw.isNullOrBlank()) return null
    val hex = raw.removePrefix("#")
    val value = hex.toLongOrNull(16) ?: return null
    return when (hex.length) {
        6 -> (0xFF000000 or value).toInt()
        8 -> value.toInt()
        else -> null
    }
}

private val FOLDER_COLORS = listOf(
    "#D32F2F", "#F57C00", "#AFB42B", "#388E3C", "#00796B", "#0288D1", "#5E35B1", "#C2185B", "#6D4C41", "#455A64",
)

class FoldersScreen : AppScreen() {
    override val dest: Dest get() = Dest.Folders
    private lateinit var state: StateFrame
    private val adapter = RowsAdapter<ChatFolderResponse, FolderRow>({ it.id }, { parent, item ->
        FolderRow(parent.context, { item()?.let { edit(it) } }, { item()?.let { delete(it) } })
    }) { row, f -> row.bind(f) }

    override fun build(): View {
        val rv = context.list(adapter).apply { insetsPadding(bottom = true) }
        return page(string(R.string.folders_title), actions = {
            iconButton(R.drawable.ic_plus, string(R.string.folders_new), { it.text }) { edit(null) }
        }) {
            state = add(StateFrame(context, rv), MATCH, 0) { weight = 1f }
            // cache-first: сначала папки из кэша (мгновенно, без спиннера), затем сеть.
            launch {
                val cached = ChatCache.loadFolders(context)
                if (cached.isNotEmpty()) show(cached)
                reload()
            }
        }
    }

    private fun show(f: List<ChatFolderResponse>) {
        adapter.items = f
        if (f.isEmpty()) state.empty(string(R.string.folders_empty), string(R.string.folders_new)) { edit(null) } else state.content()
    }

    private suspend fun reload() {
        try {
            val fresh = vm.api.chatFolders()
            show(fresh)
            // Успешную загрузку кладём в кэш: экран «Чаты» и следующий запуск покажут её без сети.
            ChatCache.saveFolders(context, fresh)
        } catch (e: Exception) {
            // При показанном (кэшированном) списке ошибку не выводим — тихо обновимся позже.
            if (adapter.items.isEmpty()) state.error(apiErrorText(context, e)) { state.loading(); launch { reload() } }
        }
    }

    private fun delete(f: ChatFolderResponse) = app.overlays.confirm(context, f.title, string(R.string.folders_delete_confirm), string(R.string.common_delete), danger = true) {
        launch {
            try { vm.api.deleteChatFolder(f.id) } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
            reload()
        }
    }

    private fun edit(f: ChatFolderResponse?) {
        var color = f?.color ?: FOLDER_COLORS.first()
        var busy = false
        lateinit var title: android.widget.EditText
        lateinit var error: TextView
        lateinit var d: Dialog
        d = Dialog(context, string(if (f == null) R.string.folders_new else R.string.common_edit), body = {
            title = labeledField(string(R.string.folders_title_hint), f?.title.orEmpty(), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            text(string(R.string.folders_color), Type.Subtitle) { color { it.muted }; margins(start = 16.dp, top = 14.dp, bottom = 8.dp) }
            val swatches = FOLDER_COLORS.map { hex ->
                ImageView(context).apply {
                    background = oval(parseFolderColor(hex) ?: 0)
                    imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
                    setPadding(8.dp, 8.dp, 8.dp, 8.dp)
                    contentDescription = hex
                }
            }
            fun render() = swatches.forEachIndexed { i, v -> if (FOLDER_COLORS[i].equals(color, true)) v.setImageResource(R.drawable.ic_check) else v.setImageDrawable(null) }
            add(FlowLayout(context)) {
                swatches.forEachIndexed { i, v ->
                    v.setOnClickListener { color = FOLDER_COLORS[i]; render() }
                    addView(v, android.view.ViewGroup.MarginLayoutParams(38.dp, 38.dp).apply { marginEnd = 10.dp; bottomMargin = 10.dp })
                }
            }
            render()
            error = errorLine()
        }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_save) to {
                val t = title.text.toString().trim()
                if (t.isNotEmpty() && !busy) {
                    busy = true
                    launch {
                        try {
                            if (f == null) vm.api.createChatFolder(t, color, null) else vm.api.updateChatFolder(f.id, t, color, f.sortOrder)
                            d.dismiss()
                            reload()
                        } catch (e: Exception) { error.setOrHide(apiErrorText(context, e)) } finally { busy = false }
                    }
                }
                false
            },
        ))
        app.overlays.show(d)
    }

    private class FolderRow(context: android.content.Context, onEdit: () -> Unit, onDelete: () -> Unit) : LinearLayout(context) {
        private val dot = View(context)
        private lateinit var title: TextView
        private lateinit var count: TextView

        init {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64.dp
            setPadding(20.dp, 4.dp, 4.dp, 4.dp)
            addView(dot, LayoutParams(36.dp, 36.dp))
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 16.dp)
                title = text(null, Type.RowTitle) { singleLine() }
                count = text(null, Type.Preview) { color { it.muted }; margins(top = 2.dp) }
            }
            iconButton(R.drawable.ic_edit, context.getString(R.string.common_edit)) { onEdit() }
            iconButton(R.drawable.ic_trash, context.getString(R.string.common_delete)) { onDelete() }
            clickable { onEdit() }
        }

        fun bind(f: ChatFolderResponse) {
            dot.background = oval(parseFolderColor(f.color) ?: avatarColor(f.id))
            title.text = f.title
            count.text = context.getString(R.string.folders_chats_count, f.chatCount)
        }
    }
}
