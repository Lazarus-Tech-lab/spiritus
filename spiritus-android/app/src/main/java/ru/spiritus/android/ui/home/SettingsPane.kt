package ru.spiritus.android.ui.home

import android.view.Gravity
import ru.spiritus.android.nowplaying.nowPlayingFlag
import ru.spiritus.android.nowplaying.setNowPlayingFlag
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.SettingsSectionKind
import ru.spiritus.android.ui.appVersion
import ru.spiritus.android.ui.inviteFriends
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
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
    private lateinit var languageRow: SettingsRowView
    private lateinit var serverRow: SettingsRowView
    private var adminRow: SettingsRowView? = null

    val view: View = ScrollView(ctx).apply {
        bg { it.surf }
        isFillViewport = true
        addView(ctx.vbox {
            insetsPadding(top = true)
            if (tablet) pad(24.dp, 0, 24.dp, 0)
            text(ctx.getString(R.string.settings_title), Type.Screen) { pad(if (tablet) 4.dp else 20.dp, 14.dp, 20.dp, 14.dp) }
            // #581: одна колонка карточек-секций; на планшете — фиксированной ширины (~520dp) по центру.
            val maxW = 520.dp
            val column = add(object : LinearLayout(ctx) {
                // не шире 520dp, но и не шире доступного места (планшет в портрете)
                override fun onMeasure(w: Int, h: Int) {
                    val cap = if (tablet) minOf(View.MeasureSpec.getSize(w), maxW) else View.MeasureSpec.getSize(w)
                    super.onMeasure(View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.EXACTLY), h)
                }
            }.apply { orientation = LinearLayout.VERTICAL }, MATCH, WRAP).apply {
                if (!tablet) pad(12.dp, 0, 12.dp, 0)
                groupAccount(this)
                groupSection(this, R.string.settings_group_notifications, SettingsSectionKind.NOTIFICATIONS)
                groupSection(this, R.string.settings_group_privacy, SettingsSectionKind.PRIVACY)
                groupSection(this, R.string.settings_group_data, SettingsSectionKind.DATA)
                groupSection(this, R.string.settings_group_chats, SettingsSectionKind.CHATS)
                groupCalls(this); groupDevices(this); groupLanguage(this); groupAbout(this)
                spaceChildren(this)
            }
            if (tablet) (column.layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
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

    private fun groupAccount(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.settings_group_account), tablet) {
        // #492: аккаунты на устройстве — рядом с сервером.
        settingsRow(ctx.getString(R.string.accounts_title)) { owner.open(Dest.Accounts) }
        serverRow = settingsRow(ctx.getString(R.string.settings_server), "") { owner.open(Dest.ServerManage) }
        settingsRow(ctx.getString(R.string.drawer_invite)) { inviteFriends(ctx, vm.currentServer.value) }
        adminRow = settingsRow(ctx.getString(R.string.settings_admin), ctx.getString(R.string.redesign_admin_tag)) { owner.open(Dest.Admin) }
        adminRow?.view?.visibility = View.GONE
    }

    /** #625: секция — одна строка-вход во вложенный экран. */
    private fun groupSection(col: LinearLayout, titleRes: Int, kind: SettingsSectionKind) = col.settingsGroup(null, tablet) {
        settingsRow(ctx.getString(titleRes)) { owner.open(Dest.SettingsSection(kind)) }
    }

    private fun groupCalls(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.settings_group_calls), tablet) {
        settingsRow(ctx.getString(R.string.call_settings_title)) { owner.open(Dest.CallSettings) }
    }

    private fun groupDevices(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.settings_group_devices), tablet) {
        settingsRow(ctx.getString(R.string.settings_sessions)) { owner.open(Dest.Sessions) }
        // #350: микрофон для голосовых — авто / телефон / гарнитура.
        micRow = settingsRow(ctx.getString(R.string.mic_title), micLabel()) { pickMic() }
    }

    private fun groupLanguage(col: LinearLayout) = col.settingsGroup(ctx.getString(R.string.settings_group_language), tablet) {
        languageRow = settingsRow(ctx.getString(R.string.settings_language), "") { owner.open(Dest.LanguagePicker) }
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

    /** Подписки на значения строк; вызывать из экрана-владельца после построения. */
    fun bind() {
        with(owner) {
            vm.language.watch { languageRow.setValue(languageLabel(it)) }
            vm.currentServer.watch { serverRow.setValue(it?.hostLabel() ?: "") }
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
}

fun themeModeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_mode_system
    ThemeMode.LIGHT -> R.string.theme_mode_light
    ThemeMode.DARK -> R.string.theme_mode_dark
    ThemeMode.SCHEDULE -> R.string.theme_mode_schedule
}

