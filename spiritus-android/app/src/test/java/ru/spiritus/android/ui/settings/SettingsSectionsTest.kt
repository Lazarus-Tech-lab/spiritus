package ru.spiritus.android.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.R
import ru.spiritus.android.StartupTestApp
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.SettingsSectionKind
import ru.spiritus.android.ui.destFromKey
import ru.spiritus.android.ui.encode

/** #625: главный экран — только строки-входы; секции содержат прежний набор строк. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = StartupTestApp::class)
class SettingsSectionsTest {
    private val expected = mapOf(
        SettingsSectionKind.CHATS to listOf(R.string.settings_theme, R.string.bg_title_all, R.string.settings_folders, R.string.settings_stickers,
            R.string.emoji_title, R.string.redesign_reactions_title, R.string.redesign_scroll_on_keyboard, R.string.emojisuggest_setting,
            R.string.emojisuggest_auto, R.string.settings_sticker_hints, R.string.settings_sticker_hints_mine),
        SettingsSectionKind.PRIVACY to listOf(R.string.privacy_avatar_title, R.string.privacy_calls_title, R.string.now_playing_title, R.string.now_playing_apps_title, R.string.settings_permissions),
        SettingsSectionKind.NOTIFICATIONS to listOf(R.string.settings_notifications, R.string.settings_notifications_daemon),
        SettingsSectionKind.DATA to listOf(R.string.settings_data, R.string.autodl_title),
    )

    @Test fun destRoundTrip() {
        for (k in SettingsSectionKind.values()) {
            val d = Dest.SettingsSection(k)
            assertEquals(d, destFromKey(d.encode()))
        }
        assertEquals(null, destFromKey("SettingsSection:NOPE"))
    }

    private fun check(qualifiers: String) = SettingsHarness(qualifiers).run {
        val ctx = activity
        showSettingsTab()
        val main = texts()
        for (k in SettingsSectionKind.values()) assertTrue("главный: нет строки секции $k", SettingsSections.titleRes(k).let { main.contains(ctx.getString(it)) })
        for (id in expected.values.flatten()) {
            // подпись строки может совпадать с названием секции — это строка-вход
            if (id == R.string.settings_notifications) continue // та же подпись у других элементов главного экрана
            if (ctx.getString(id) in SettingsSectionKind.values().map { ctx.getString(SettingsSections.titleRes(it)) }) continue
            assertTrue("на главном не должно быть «${ctx.getString(id)}»", !main.contains(ctx.getString(id)))
        }
        for ((kind, ids) in expected) {
            open(Dest.SettingsSection(kind))
            val t = texts()
            for (id in ids) assertTrue("секция $kind: нет «${ctx.getString(id)}»", t.contains(ctx.getString(id)))
            back()
        }
    }

    @Test fun phone() = check(SettingsDevices.all[0].second)

    @Test fun tabletLand() = check(SettingsDevices.all[2].second)
}
