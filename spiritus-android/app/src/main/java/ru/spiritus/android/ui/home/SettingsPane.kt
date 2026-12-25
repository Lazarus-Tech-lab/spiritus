package ru.spiritus.android.ui.home

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.appVersion
import ru.spiritus.android.ui.inviteFriends
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.shareAppLogs
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.VimSchemes
import ru.spiritus.android.ui.widgets.SettingsRowView
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow

/**
 * Раздел «Настройки» по макету #253 (§2.7 телефон, §2.16 планшет — две колонки).
 * Стикеры и «Пригласить друзей» переехали сюда из бокового меню.
 */
class SettingsPane(private val owner: AppScreen, private val tablet: Boolean) {
    private val ctx = owner.context
    private val vm = owner.vm
    private var isAdmin = false
    private lateinit var themeRow: SettingsRowView
    private lateinit var languageRow: SettingsRowView
    private lateinit var serverRow: SettingsRowView
    private var tabletFoldersRow: SettingsRowView? = null
    private var adminRow: SettingsRowView? = null

    val view: View = ScrollView(ctx).apply {
        bg { it.surf }
        isFillViewport = true
        addView(ctx.vbox {
            insetsPadding(top = true)
            if (tablet) pad(24.dp, 0, 24.dp, 0)
            text(ctx.getString(R.string.settings_title), Type.Screen) { pad(if (tablet) 4.dp else 20.dp, 14.dp, 20.dp, 14.dp) }
            if (tablet) {
                hbox {
                    gravity = Gravity.TOP
                    val left = vbox(0, WRAP) { weight = 1f }
                    val right = vbox(0, WRAP) { weight = 1f; margins(start = 12.dp) }
                    groupChat(left); groupLook(right)
                    groupData(left); groupSecurity(right)
                    groupAbout(left)
                    spaceChildren(left); spaceChildren(right)
                }
            } else {
                vbox {
                    pad(12.dp, 0, 12.dp, 0)
                    groupChat(this); groupLook(this); groupData(this); groupSecurity(this); groupAbout(this)
                    spaceChildren(this)
                }
            }
            text(ctx.getString(R.string.settings_version, appVersion(ctx)), Type.Subtitle, MATCH) {
                gravity = Gravity.CENTER
                color { it.muted }
                pad(0, 20.dp, 0, 24.dp)
            }
        }, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
    }

    private fun spaceChildren(col: LinearLayout) {
        for (i in 1 until col.childCount) (col.getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = 12.dp
    }

    private var micRow: ru.spiritus.android.ui.widgets.SettingsRowView? = null

    private fun micLabel(): String = ctx.getString(when (ru.spiritus.android.core.MicSource.get(ctx)) {
        ru.spiritus.android.core.MicSource.PHONE -> R.string.mic_phone
        ru.spiritus.android.core.MicSource.HEADSET -> R.string.mic_headset
        else -> R.string.mic_auto
    })

    /** #350: выбор микрофона для голосовых; гарнитура не подключена — подсказка, что сейчас запишет телефон. */
    private fun pickMic() {
        val values = listOf(ru.spiritus.android.core.MicSource.AUTO, ru.spiritus.android.core.MicSource.PHONE, ru.spiritus.android.core.MicSource.HEADSET)
        val labels = listOf(ctx.getString(R.string.mic_auto), ctx.getString(R.string.mic_phone), ctx.getString(R.string.mic_headset) +
            if (ru.spiritus.android.core.MicSource.headsetConnected(ctx)) "" else " · " + ctx.getString(R.string.mic_headset_absent))
        owner.app.overlays.choose(ctx, ctx.getString(R.string.mic_title), labels, values.indexOf(ru.spiritus.android.core.MicSource.get(ctx))) { i ->
            ru.spiritus.android.core.MicSource.set(ctx, values[i])
            micRow?.setValue(micLabel())
        }
    }

    private fun groupChat(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.redesign_settings_group_chat), tablet) {
        settingsRow(ctx.getString(R.string.settings_notifications)) { owner.open(Dest.Notifications) }
        settingsRow(ctx.getString(R.string.settings_folders)) { owner.open(Dest.Folders) }
        settingsRow(ctx.getString(R.string.settings_stickers)) { owner.open(Dest.Stickers) }
        settingsRow(ctx.getString(R.string.emoji_title)) { owner.open(Dest.Emojis) }
        settingsRow(ctx.getString(R.string.redesign_reactions_title)) { owner.open(Dest.ReactionSettings) }
        settingsRow(ctx.getString(R.string.bg_title_all)) { owner.open(Dest.ChatBackground(null)) }
        // #350: микрофон для голосовых — авто / телефон / гарнитура.
        micRow = settingsRow(ctx.getString(R.string.mic_title), micLabel()) { pickMic() }
        settingsRow(ctx.getString(R.string.drawer_invite)) { inviteFriends(ctx, vm.currentServer.value) }
        // #461: подсказки эмодзи над полем ввода и автозамена.
        var sugInitial = true
        val sug = switchRow(ctx.getString(R.string.emojisuggest_setting), checked = true) { v ->
            if (!sugInitial) owner.launch { vm.settings.setEmojiSuggest(v) }
        }
        owner.launch { vm.settings.emojiSuggest.collect { sug.isChecked = it; sugInitial = false } }
        var autoInitial = true
        val auto = switchRow(ctx.getString(R.string.emojisuggest_auto), checked = false) { v ->
            if (!autoInitial) owner.launch { vm.settings.setEmojiAutoReplace(v) }
        }
        owner.launch { vm.settings.emojiAutoReplace.collect { auto.isChecked = it; autoInitial = false } }
        // #462: подсказки стикеров по слову/эмодзи (отдельно от эмодзи).
        var hintsInitial = true
        val hints = switchRow(ctx.getString(R.string.settings_sticker_hints), checked = true) { v ->
            if (!hintsInitial) owner.launch { vm.settings.setStickerHints(v) }
        }
        owner.launch { vm.settings.stickerHints.collect { hints.isChecked = it; hintsInitial = false } }
        var mineInitial = true
        val mine = switchRow(ctx.getString(R.string.settings_sticker_hints_mine), checked = false) { v ->
            if (!mineInitial) owner.launch { vm.settings.setStickerHintsMineOnly(v) }
        }
        owner.launch { vm.settings.stickerHintsMineOnly.collect { mine.isChecked = it; mineInitial = false } }
    }

    private fun groupLook(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.redesign_settings_group_look), tablet) {
        themeRow = settingsRow(ctx.getString(R.string.settings_theme), "") { owner.open(Dest.ThemePicker) }
        if (tablet) tabletFoldersRow = settingsRow(ctx.getString(R.string.redesign_tablet_folders), "") { pickTabletFolders() }
        languageRow = settingsRow(ctx.getString(R.string.settings_language), "") { owner.open(Dest.LanguagePicker) }
        var initial = true
        val sw = switchRow(ctx.getString(R.string.redesign_scroll_on_keyboard), checked = true) { v ->
            if (!initial) owner.launch { vm.settings.setScrollOnKeyboard(v) }
        }
        owner.launch { vm.settings.scrollOnKeyboard.collect { sw.isChecked = it; initial = false } }
    }

    private fun groupData(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.redesign_settings_group_data), tablet) {
        settingsRow(ctx.getString(R.string.settings_data)) { owner.open(Dest.DataStorage) }
        settingsRow(ctx.getString(R.string.call_settings_title)) { owner.open(Dest.CallSettings) }
        settingsRow(ctx.getString(R.string.autodl_title)) { owner.open(Dest.AutoDownload) }
        val sw = switchRow(ctx.getString(R.string.settings_notifications_daemon), checked = vm.daemonEnabled.value) { v ->
            if (v != vm.daemonEnabled.value) vm.setDaemonEnabled(v)
        }
        owner.launch { vm.daemonEnabled.collect { sw.isChecked = it } }
        // #492: аккаунты на устройстве — рядом с сервером.
        settingsRow(ctx.getString(R.string.accounts_title)) { owner.open(Dest.Accounts) }
        serverRow = settingsRow(ctx.getString(R.string.settings_server), "") { owner.open(Dest.ServerManage) }
    }

    private fun groupSecurity(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.redesign_settings_group_security), tablet) {
        settingsRow(ctx.getString(R.string.privacy_avatar_title)) { owner.open(Dest.AvatarPrivacy) }
        settingsRow(ctx.getString(R.string.privacy_calls_title)) { owner.open(Dest.CallsPrivacy) }
        // #334: «Сейчас слушаю» — выкл. по умолчанию; без доступа к уведомлениям не включается.
        var npSync = false
        var npSwitchOff: (() -> Unit)? = null
        val npSwitch = switchRow(ctx.getString(R.string.now_playing_title), ctx.getString(R.string.now_playing_desc), checked = false) { v ->
            if (npSync) return@switchRow
            if (v && !ru.spiritus.android.nowplaying.hasNowPlayingAccess(ctx)) {
                npSync = true; npSwitchOff?.invoke(); npSync = false
                owner.app.overlays.show(Dialog(ctx, ctx.getString(R.string.now_playing_access_title),
                    ctx.getString(R.string.now_playing_access_text),
                    buttons = listOf(
                        ctx.getString(R.string.now_playing_open_settings) to {
                            runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            true
                        },
                        ctx.getString(R.string.common_close) to { true })))
            } else owner.launch { vm.settings.setNowPlayingEnabled(v) }
        }
        npSwitchOff = { npSwitch.isChecked = false }
        owner.launch { vm.settings.nowPlayingEnabled.collect { npSync = true; npSwitch.isChecked = it && ru.spiritus.android.nowplaying.hasNowPlayingAccess(ctx); npSync = false } }
        settingsRow(ctx.getString(R.string.settings_permissions)) { owner.open(Dest.Permissions) }
        settingsRow(ctx.getString(R.string.settings_sessions)) { owner.open(Dest.Sessions) }
        adminRow = settingsRow(ctx.getString(R.string.settings_admin), ctx.getString(R.string.redesign_admin_tag)) { owner.open(Dest.Admin) }
        adminRow?.view?.visibility = View.GONE
    }

    private fun groupAbout(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.redesign_settings_group_about), tablet) {
        settingsRow(ctx.getString(R.string.settings_check_updates)) { owner.app.checkUpdates() }
        settingsRow(ctx.getString(R.string.settings_send_logs)) { shareAppLogs(ctx) }
        settingsRow(ctx.getString(R.string.settings_about)) {
            owner.app.overlays.show(Dialog(ctx, ctx.getString(R.string.about_title),
                ctx.getString(R.string.about_text, appVersion(ctx), vm.currentServer.value?.hostLabel() ?: ""),
                buttons = listOf(ctx.getString(R.string.common_close) to { true })))
        }
    }

    private fun pickTabletFolders() {
        owner.launch {
            val current = vm.settings.tabletFolders.first()
            val options = listOf(ctx.getString(R.string.redesign_tablet_folders_side), ctx.getString(R.string.redesign_tablet_folders_top))
            owner.app.overlays.choose(ctx, ctx.getString(R.string.redesign_tablet_folders), options, if (current == "top") 1 else 0) { i ->
                owner.launch { vm.settings.setTabletFolders(if (i == 1) "top" else "side") }
            }
        }
    }

    /** Подписки на значения строк; вызывать из экрана-владельца после построения. */
    fun bind() {
        with(owner) {
            combine(vm.themePalette, vm.themeMode) { p, m -> p to m }.watch { (p, m) -> themeRow.setValue(themeLabel(p, m)) }
            vm.language.watch { languageRow.setValue(languageLabel(it)) }
            vm.currentServer.watch { serverRow.setValue(it?.hostLabel() ?: "") }
            vm.settings.tabletFolders.watch {
                tabletFoldersRow?.setValue(ctx.getString(if (it == "top") R.string.redesign_tablet_folders_top else R.string.redesign_tablet_folders_side))
            }
        }
        owner.launch {
            isAdmin = runCatching { vm.api.adminSettings() }.isSuccess
            adminRow?.view?.visibility = if (isAdmin) View.VISIBLE else View.GONE
        }
    }

    private fun languageLabel(lang: String): String = when (lang) {
        "ru" -> ctx.getString(R.string.language_ru)
        "en" -> ctx.getString(R.string.language_en)
        else -> ctx.getString(R.string.language_system)
    }

    private fun themeLabel(palette: String, mode: ThemeMode): String {
        val name = when {
            palette == ThemeIds.SPIRITUS -> "Spiritus"
            palette == ThemeIds.DYNAMIC -> ctx.getString(R.string.theme_dynamic)
            palette == ThemeIds.MATERIAL -> ctx.getString(R.string.theme_material)
            else -> VimSchemes.firstOrNull { ThemeIds.vim(it.name) == palette }?.label ?: palette
        }
        return name + " · " + ctx.getString(themeModeLabel(mode))
    }
}

fun themeModeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_mode_system
    ThemeMode.LIGHT -> R.string.theme_mode_light
    ThemeMode.DARK -> R.string.theme_mode_dark
    ThemeMode.SCHEDULE -> R.string.theme_mode_schedule
}

