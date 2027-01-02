package ru.spiritus.android.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #625: ни один пользовательский ключ `SettingsStore` не должен потеряться при переносе настроек
 * во вложенные экраны. Новый ключ без классификации роняет тест.
 */
class SettingsKeysCoverageTest {
    /** Ключи, которые меняются на главном экране «Настроек» или в его подэкранах (не секциях). */
    private val mainKeys = setOf(
        "theme_id", "theme_mode", "theme_night_from", "theme_night_to", "text_scale", "language",
        "notif_dm", "notif_group", "notif_channel", "notif_show_text", "media_auto_clean_days",
        "reaction_set", "call_ringtone", "call_vibrate", "call_system_integration",
        "autodl_wifi", "autodl_mobile", "autodl_limit_mb", "push_enabled",
    )

    /** Служебные: сервера, кэши, недавние, состояние UI звонка — пользователь их в настройках не видит. */
    private val internalKeys = setOf(
        "servers_json", "current_server_id", "onboarding_done", "record_mode",
        "emoji_recents", "emoji_tone", "reaction_recents", "sticker_recents", "sticker_favorites",
        "chat_backgrounds_cache", "push_endpoint_id", "push_distributor", "push_endpoint_url", "push_registration_id",
        "call_thumb_corner", "call_split_side", "last_reported_version",
    )

    /** Все ключи `SettingsStore`: литералы в `*PreferencesKey("…")`; `$id` в имени — шаблон (`*`). */
    private fun storeKeys(): Set<String> {
        val src = listOf("src/main/java/ru/spiritus/android/core/SettingsStore.kt", "app/src/main/java/ru/spiritus/android/core/SettingsStore.kt")
            .map { java.io.File(it) }.first { it.exists() }.readText()
        return Regex("""(?:stringSet|string|boolean|int|float|long|double)PreferencesKey\("([^"]+)"\)""").findAll(src)
            .map { it.groupValues[1].replace(Regex("""\$\w+"""), "*") }.toSet()
    }

    @Test fun everyKeyIsClassified() {
        val section = SettingsSections.keys.values.flatten().toSet()
        val keys = storeKeys()
        val classified = section + mainKeys + internalKeys
        assertTrue("нет классификации для: ${keys - classified}", (keys - classified).isEmpty())
        assertTrue("лишние ключи в реестре (нет в SettingsStore): ${classified - keys}", (classified - keys).isEmpty())
    }

    @Test fun categoriesDoNotOverlap() {
        val section = SettingsSections.keys.values.flatMap { it }
        assertEquals("ключ в нескольких секциях", section.size, section.toSet().size)
        assertTrue((section.toSet() intersect mainKeys).isEmpty())
        assertTrue((section.toSet() intersect internalKeys).isEmpty())
        assertTrue((mainKeys intersect internalKeys).isEmpty())
    }

    /**
     * Все ключи `SettingsStore` «до» переноса (сняты с master перед #625). Каждый должен остаться
     * в хранилище и быть отнесён к секции, главному экрану или служебным — то есть не потеряться.
     */
    @Test fun noKeyLostSinceBefore() {
        val before = setOf(
            "servers_json", "current_server_id", "theme_id", "theme_mode", "theme_night_from", "theme_night_to",
            "language", "onboarding_done", "daemon_enabled", "record_mode", "text_scale",
            "notif_dm", "notif_group", "notif_channel", "notif_show_text", "media_auto_clean_days",
            "emoji_recents", "emoji_tone", "reaction_recents", "reaction_set", "sticker_recents", "sticker_favorites",
            "push_enabled", "call_ringtone", "call_vibrate", "call_system_integration", "scroll_on_keyboard",
            "chat_backgrounds_cache", "sticker_hints", "sticker_hints_mine_only", "emoji_suggest", "emoji_auto_replace",
            "tablet_folders", "push_endpoint_id", "push_distributor", "push_endpoint_url", "push_registration_id",
            "call_thumb_corner", "now_playing_a_*", "call_split_side", "autodl_wifi", "autodl_mobile", "autodl_limit_mb",
        )
        val classified = SettingsSections.keys.values.flatten().toSet() + mainKeys + internalKeys
        assertTrue("пропали из SettingsStore: ${before - storeKeys()}", (before - storeKeys()).isEmpty())
        assertTrue("не выведены ни на одном экране: ${before - classified}", (before - classified).isEmpty())
    }

    /** Состав выведенных в секции ключей «до» (снят с master перед переносом). */
    @Test fun sectionKeysUnchangedFromBefore() {
        val before = setOf(
            "scroll_on_keyboard", "emoji_suggest", "emoji_auto_replace", "sticker_hints", "sticker_hints_mine_only",
            "tablet_folders", "daemon_enabled", "now_playing_a_*",
            "now_playing_apps_a_*", "now_playing_seen_a_*",
        )
        assertEquals(before, SettingsSections.keys.values.flatten().toSet())
    }
}
