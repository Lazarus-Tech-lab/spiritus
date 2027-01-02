package ru.spiritus.android.ui.settings

import android.widget.LinearLayout
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.nowplaying.nowPlayingFlag
import ru.spiritus.android.nowplaying.setNowPlayingFlag
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.SettingsSectionKind
import ru.spiritus.android.ui.home.themeModeLabel
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.VimSchemes
import ru.spiritus.android.ui.widgets.SettingsRowView
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow

/** Строки секции, значения которых обновляются подписками (#625). */
class SectionRows(var themeRow: SettingsRowView? = null, var tabletFoldersRow: SettingsRowView? = null)

/**
 * #625: содержимое вложенных экранов секций «Настроек» (раньше — группы в `SettingsPane`).
 * [keys] — реестр ключей `SettingsStore`, выведенных прямо в секции; сверяется `SettingsKeysCoverageTest`.
 */
object SettingsSections {
    val keys: Map<SettingsSectionKind, Set<String>> = mapOf(
        SettingsSectionKind.CHATS to setOf("scroll_on_keyboard", "emoji_suggest", "emoji_auto_replace", "sticker_hints", "sticker_hints_mine_only", "tablet_folders"),
        SettingsSectionKind.PRIVACY to setOf("now_playing_a_*", "now_playing_apps_a_*", "now_playing_seen_a_*"),
        SettingsSectionKind.NOTIFICATIONS to setOf("daemon_enabled"),
        SettingsSectionKind.DATA to emptySet(),
    )

    fun titleRes(kind: SettingsSectionKind): Int = when (kind) {
        SettingsSectionKind.CHATS -> R.string.settings_group_chats
        SettingsSectionKind.PRIVACY -> R.string.settings_group_privacy
        SettingsSectionKind.NOTIFICATIONS -> R.string.settings_group_notifications
        SettingsSectionKind.DATA -> R.string.settings_group_data
    }

    fun build(kind: SettingsSectionKind, owner: AppScreen, col: LinearLayout, tablet: Boolean): SectionRows = when (kind) {
        SettingsSectionKind.CHATS -> chats(owner, col, tablet)
        SettingsSectionKind.PRIVACY -> { privacy(owner, col); SectionRows() }
        SettingsSectionKind.NOTIFICATIONS -> { notifications(owner, col); SectionRows() }
        SettingsSectionKind.DATA -> { data(owner, col); SectionRows() }
    }

    private fun notifications(owner: AppScreen, col: LinearLayout) {
        val ctx = owner.context; val vm = owner.vm
        col.settingsGroup(null) {
            settingsRow(ctx.getString(R.string.settings_notifications)) { owner.open(Dest.Notifications) }
            val sw = switchRow(ctx.getString(R.string.settings_notifications_daemon), checked = vm.daemonEnabled.value) { v ->
                if (v != vm.daemonEnabled.value) vm.setDaemonEnabled(v)
            }
            owner.launch { vm.daemonEnabled.collect { sw.isChecked = it } }
        }
    }

    private fun data(owner: AppScreen, col: LinearLayout) {
        val ctx = owner.context
        col.settingsGroup(null) {
            settingsRow(ctx.getString(R.string.settings_data)) { owner.open(Dest.DataStorage) }
            settingsRow(ctx.getString(R.string.autodl_title)) { owner.open(Dest.AutoDownload) }
        }
    }

    private fun chats(owner: AppScreen, col: LinearLayout, tablet: Boolean): SectionRows {
        val ctx = owner.context; val vm = owner.vm
        val rows = SectionRows()
        col.settingsGroup(null) {
            rows.themeRow = settingsRow(ctx.getString(R.string.settings_theme), "") { owner.open(Dest.ThemePicker) }
            if (tablet) rows.tabletFoldersRow = settingsRow(ctx.getString(R.string.redesign_tablet_folders), "") { pickTabletFolders(owner) }
            settingsRow(ctx.getString(R.string.bg_title_all)) { owner.open(Dest.ChatBackground(null)) }
            settingsRow(ctx.getString(R.string.settings_folders)) { owner.open(Dest.Folders) }
            settingsRow(ctx.getString(R.string.settings_stickers)) { owner.open(Dest.Stickers) }
            settingsRow(ctx.getString(R.string.emoji_title)) { owner.open(Dest.Emojis) }
            settingsRow(ctx.getString(R.string.redesign_reactions_title)) { owner.open(Dest.ReactionSettings) }
            var scrollInitial = true
            val scrollSw = switchRow(ctx.getString(R.string.redesign_scroll_on_keyboard), checked = true) { v ->
                if (!scrollInitial) owner.launch { vm.settings.setScrollOnKeyboard(v) }
            }
            owner.launch { vm.settings.scrollOnKeyboard.collect { scrollSw.isChecked = it; scrollInitial = false } }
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
        return rows
    }

    private fun privacy(owner: AppScreen, col: LinearLayout) {
        val ctx = owner.context
        col.settingsGroup(null) {
            settingsRow(ctx.getString(R.string.privacy_avatar_title)) { owner.open(Dest.AvatarPrivacy) }
            settingsRow(ctx.getString(R.string.privacy_calls_title)) { owner.open(Dest.CallsPrivacy) }
            settingsRow(ctx.getString(R.string.change_password_title)) { owner.open(Dest.ChangePassword) }
            // #334: «Сейчас слушаю» — выкл. по умолчанию; без доступа к уведомлениям не включается.
            var npSync = false
            val npc = (ctx.applicationContext as ru.spiritus.android.SpiritusApp).container
            var npSwitchOff: (() -> Unit)? = null
            var npAppsRow: ru.spiritus.android.ui.widgets.SettingsRowView? = null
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
                } else owner.launch { npc.setNowPlayingFlag(v) }
            }
            npSwitchOff = { npSwitch.isChecked = false }
            owner.launch {
                npc.nowPlayingFlag().collect {
                    val access = ru.spiritus.android.nowplaying.hasNowPlayingAccess(ctx)
                    npSync = true; npSwitch.isChecked = it && access; npSync = false
                    npAppsRow?.view?.alpha = if (it && access) 1f else 0.4f
                    // #573: доступ отозван, флаг остался — сбросить, чтобы переключатель и поведение совпадали.
                    if (it && !access) npc.setNowPlayingFlag(false)
                }
            }
            // #741: выбор приложений — доступен, только когда показ включён.
            val appsRow = settingsRow(ctx.getString(R.string.now_playing_apps_title), subtitle = ctx.getString(R.string.now_playing_apps_desc)) { if (npSwitch.isChecked) owner.open(Dest.NowPlayingApps) }
            appsRow.view.alpha = if (npSwitch.isChecked) 1f else 0.4f
            npAppsRow = appsRow
            settingsRow(ctx.getString(R.string.settings_permissions)) { owner.open(Dest.Permissions) }
        }
    }

    private fun pickTabletFolders(owner: AppScreen) {
        val ctx = owner.context; val vm = owner.vm
        owner.launch {
            val current = vm.settings.tabletFolders.first()
            val options = listOf(ctx.getString(R.string.redesign_tablet_folders_side), ctx.getString(R.string.redesign_tablet_folders_top))
            owner.app.overlays.choose(ctx, ctx.getString(R.string.redesign_tablet_folders), options, if (current == "top") 1 else 0) { i ->
                owner.launch { vm.settings.setTabletFolders(if (i == 1) "top" else "side") }
            }
        }
    }

    fun themeLabel(owner: AppScreen, palette: String, mode: ThemeMode): String {
        val ctx = owner.context
        val name = when {
            palette == ThemeIds.SPIRITUS -> "Spiritus"
            palette == ThemeIds.DYNAMIC -> ctx.getString(R.string.theme_dynamic)
            palette == ThemeIds.MATERIAL -> ctx.getString(R.string.theme_material)
            else -> VimSchemes.firstOrNull { ThemeIds.vim(it.name) == palette }?.label ?: palette
        }
        return name + " · " + ctx.getString(themeModeLabel(mode))
    }
}

/** #625: вложенный экран секции «Настроек». */
class SettingsSectionScreen(private val kind: SettingsSectionKind) : SettingsScreenBase() {
    override val dest: Dest get() = Dest.SettingsSection(kind)
    override val titleRes: Int get() = SettingsSections.titleRes(kind)
    private var rows = SectionRows()

    override fun content(col: LinearLayout) {
        rows = SettingsSections.build(kind, this, col, app.isTablet)
    }

    override fun onShown() {
        combine(vm.themePalette, vm.themeMode) { p, m -> p to m }.watch { (p, m) -> rows.themeRow?.setValue(SettingsSections.themeLabel(this, p, m)) }
        vm.settings.tabletFolders.watch {
            rows.tabletFoldersRow?.setValue(context.getString(if (it == "top") R.string.redesign_tablet_folders_top else R.string.redesign_tablet_folders_side))
        }
    }
}
