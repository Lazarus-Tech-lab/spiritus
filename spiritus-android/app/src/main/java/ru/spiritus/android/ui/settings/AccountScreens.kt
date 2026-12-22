package ru.spiritus.android.ui.settings

import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatFolderResponse
import ru.spiritus.android.data.SessionResponse
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.FlowLayout
import ru.spiritus.android.ui.formatFullDateTime
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow

/** Цвета папок (как раньше). */
val FOLDER_COLORS = listOf("#D32F2F", "#F57C00", "#AFB42B", "#388E3C", "#00796B", "#0288D1", "#5E35B1", "#C2185B", "#6D4C41", "#455A64")

fun parseFolderColor(raw: String?): Int? {
    val hex = raw?.removePrefix("#") ?: return null
    val v = hex.toLongOrNull(16) ?: return null
    return when (hex.length) { 6 -> (0xFF000000 or v).toInt(); 8 -> v.toInt(); else -> null }
}

/** «Папки чатов»: список папок (число чатов), создать, переименовать/цвет, удалить. */
class FoldersScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.Folders
    override val titleRes: Int get() = R.string.folders_title
    private var folders: List<ChatFolderResponse> = emptyList()
    private var loaded = false

    override fun onShown() { reload() }

    private fun reload() = launch {
        runCatching { vm.api.chatFolders() }.onSuccess { folders = it.sortedBy { f -> f.sortOrder ?: 0 } }.onFailure { app.toast(apiErrorText(context, it)) }
        loaded = true
        rebuild()
        runCatching { vm.repo.refreshFolders() }
    }

    override fun content(col: LinearLayout) {
        col.settingsGroup(null) {
            if (loaded && folders.isEmpty()) text(string(R.string.folders_empty), Type.Preview, MATCH) { color { it.muted }; pad(18.dp, 8.dp, 18.dp, 8.dp) }
            for (f in folders) settingsRow(f.title, string(R.string.folders_chats_count, f.chatCount.toInt()), iconRes = R.drawable.ic_folder) { menu(f) }
                .also { row -> parseFolderColor(f.color)?.let { c -> (row.view.getChildAt(0) as? android.widget.ImageView)?.imageTintList = android.content.res.ColorStateList.valueOf(c) } }
        }
        col.button(string(R.string.folders_new)) { edit(null) }
    }

    private fun menu(f: ChatFolderResponse) = app.overlays.show(Sheet(context, f.title, listOf(
        MenuItem(string(R.string.common_edit), R.drawable.ic_edit) { edit(f) },
        MenuItem(string(R.string.common_delete), R.drawable.ic_trash, danger = true) {
            app.overlays.confirm(context, string(R.string.common_delete), string(R.string.folders_delete_confirm, f.title), string(R.string.common_delete), danger = true) {
                launch { runCatching { vm.api.deleteChatFolder(f.id) }.onFailure { app.toast(apiErrorText(context, it)) }; reload() }
            }
        },
    )))

    private fun edit(existing: ChatFolderResponse?) {
        lateinit var field: EditText
        var color = existing?.color ?: FOLDER_COLORS.first()
        lateinit var swatches: FlowLayout
        fun paint() {
            for (i in 0 until swatches.childCount) {
                val c = FOLDER_COLORS[i]
                swatches.getChildAt(i).background = if (c == color) android.graphics.drawable.LayerDrawable(arrayOf(oval(Theme.palette.text), oval(Theme.palette.bg), oval(parseFolderColor(c)!!))).apply {
                    setLayerInset(1, 2.dp, 2.dp, 2.dp, 2.dp); setLayerInset(2, 5.dp, 5.dp, 5.dp, 5.dp)
                } else oval(parseFolderColor(c)!!)
            }
        }
        app.overlays.show(Dialog(context, string(if (existing == null) R.string.folders_new else R.string.common_edit), body = {
            field = add(textField(context, string(R.string.folders_title_hint)), MATCH, 48.dp) { setText(existing?.title.orEmpty()) }
            text(string(R.string.folders_color), Type.Tab) { margins(top = 16.dp, bottom = 8.dp) }
            swatches = FlowLayout(context, 8.dp)
            addView(swatches, LinearLayout.LayoutParams(MATCH, WRAP))
            for (c in FOLDER_COLORS) swatches.addView(View(context).apply { setOnClickListener { color = c; paint() }; contentDescription = c }, LinearLayout.LayoutParams(34.dp, 34.dp))
            paint()
        }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_save) to {
                val t = field.text.toString().trim()
                if (t.isNotEmpty()) launch {
                    runCatching {
                        if (existing == null) vm.api.createChatFolder(t, color, folders.size) else vm.api.updateChatFolder(existing.id, t, color, existing.sortOrder)
                    }.onFailure { app.toast(apiErrorText(context, it)) }
                    reload()
                }
                t.isNotEmpty()
            },
        )))
    }
}

/** «Активные сессии»: текущее устройство, остальные с выходом; выйти везде. */
class SessionsScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.Sessions
    override val titleRes: Int get() = R.string.sessions_title
    private var sessions: List<SessionResponse> = emptyList()
    private var loaded = false

    override fun onShown() { reload() }

    private fun reload() = launch {
        runCatching { vm.api.sessions() }.onSuccess { sessions = it }.onFailure { app.toast(apiErrorText(context, it)) }
        loaded = true
        rebuild()
    }

    override fun content(col: LinearLayout) {
        val locale = localeOf(context)
        fun meta(s: SessionResponse) = listOfNotNull(s.ipAddress, s.lastActivityAt?.let { string(R.string.sessions_last_activity, formatFullDateTime(it, locale)) }).joinToString(" · ")
        sessions.firstOrNull { it.current }?.let { s ->
            col.settingsGroup(string(R.string.sessions_current)) {
                settingsRow(s.deviceName ?: string(R.string.sessions_unknown_device), subtitle = meta(s), value = "", onClick = null)
            }
        }
        val others = sessions.filter { !it.current }
        col.settingsGroup(null) {
            if (loaded && others.isEmpty()) text(string(R.string.sessions_empty), Type.Preview, MATCH) { color { it.muted }; pad(18.dp, 8.dp, 18.dp, 8.dp) }
            for (s in others) settingsRow(s.deviceName ?: string(R.string.sessions_unknown_device), string(R.string.sessions_revoke), meta(s), danger = false) {
                app.overlays.confirm(context, string(R.string.sessions_revoke), s.deviceName ?: "", string(R.string.sessions_revoke), danger = true) {
                    launch { runCatching { vm.api.revokeSession(s.id) }.onFailure { app.toast(apiErrorText(context, it)) }; reload() }
                }
            }
        }
        if (others.isNotEmpty()) col.settingsGroup(null) {
            settingsRow(string(R.string.sessions_revoke_others), danger = true) {
                launch { for (s in others) runCatching { vm.api.revokeSession(s.id) }; reload() }
            }
        }
        col.settingsGroup(null) {
            settingsRow(string(R.string.profile_logout_all), danger = true) {
                app.overlays.confirm(context, string(R.string.profile_logout_all), string(R.string.profile_logout_all_confirm), string(R.string.profile_logout_all), danger = true) {
                    launch { vm.logoutAll() }
                }
            }
        }
    }
}

/** «Настройки платформы» (только админ): лимит размера файла 1–4096 МБ. */
class AdminScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.Admin
    override val titleRes: Int get() = R.string.admin_title
    private var current: Int? = null
    private var updatedAt: String? = null

    override fun onShown() {
        launch {
            runCatching { vm.api.adminSettings() }.onSuccess { current = it.maxUploadSizeMb; updatedAt = it.updatedAt }.onFailure { app.toast(apiErrorText(context, it)) }
            rebuild()
        }
    }

    override fun content(col: LinearLayout) {
        lateinit var field: EditText
        col.settingsGroup(string(R.string.admin_max_upload)) {
            field = add(textField(context, "4096"), MATCH, 48.dp) {
                margins(start = 18.dp, end = 18.dp, top = 4.dp)
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(current?.toString().orEmpty())
            }
            text(string(R.string.admin_max_upload_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 6.dp, 18.dp, 4.dp) }
            updatedAt?.let { text(formatFullDateTime(it, localeOf(context)), Type.Caption, MATCH) { color { it.muted }; pad(18.dp, 0, 18.dp, 8.dp) } }
        }
        col.button(string(R.string.admin_save)) {
            val v = field.text.toString().toIntOrNull()
            if (v == null || v !in 1..4096) { app.toast(string(R.string.admin_max_upload_hint)); return@button }
            launch {
                runCatching { vm.api.updateAdminSettings(v) }.onSuccess { current = it.maxUploadSizeMb; app.toast(string(R.string.profile_saved)) }
                    .onFailure { app.toast(apiErrorText(context, it)) }
            }
        }
    }

}
