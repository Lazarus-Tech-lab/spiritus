package ru.spiritus.android.ui.settings

import android.Manifest
import android.os.Build
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.isIgnoringBatteryOptimizations
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.openBatteryOptimizationSettings
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow

/**
 * «Разрешения»: что выдано и кнопка запроса (ROADMAP 3.1 — при старте ничего не спрашиваем,
 * только в момент действия; здесь — вручную). Отказ навсегда ведёт в настройки системы.
 */
class PermissionsScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.Permissions
    override val titleRes: Int get() = R.string.settings_permissions

    override fun onShown() = rebuild()

    override fun content(col: LinearLayout) {
        col.text(string(R.string.perm_screen_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(8.dp, 0, 8.dp, 4.dp) }
        col.settingsGroup(null) {
            perm(this, R.string.perm_notifications_title, R.string.perm_notifications_desc, R.string.perm_notifications_denied,
                if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()) {
                Build.VERSION.SDK_INT < 33 || AppPermissions.has(context, Manifest.permission.POST_NOTIFICATIONS)
            }
            perm(this, R.string.perm_microphone_title, R.string.perm_microphone_desc, R.string.perm_mic_denied, arrayOf(Manifest.permission.RECORD_AUDIO)) {
                AppPermissions.has(context, Manifest.permission.RECORD_AUDIO)
            }
            perm(this, R.string.perm_camera_title, R.string.perm_camera_desc, R.string.perm_camera_denied, arrayOf(Manifest.permission.CAMERA)) {
                AppPermissions.has(context, Manifest.permission.CAMERA)
            }
            perm(this, R.string.perm_media_title, R.string.perm_media_desc, R.string.perm_media_denied, AppPermissions.media()) {
                AppPermissions.hasAnyMedia(context)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                val fsi = AppPermissions.canUseFullScreenIntent(context)
                settingsRow(string(R.string.perm_fsi_title), string(if (fsi) R.string.onboarding_granted else R.string.perm_battery_open), string(R.string.perm_fsi_desc)) {
                    if (!fsi) AppPermissions.openFullScreenIntentSettings(context)
                }
            }
            val battery = isIgnoringBatteryOptimizations(context)
            settingsRow(string(R.string.perm_battery_title), string(if (battery) R.string.onboarding_granted else R.string.perm_battery_open), string(R.string.perm_battery_desc)) {
                if (!battery) openBatteryOptimizationSettings(context)
            }
        }
    }

    private fun perm(parent: LinearLayout, title: Int, desc: Int, denied: Int, perms: Array<String>, granted: () -> Boolean) {
        val ok = granted()
        parent.settingsRow(string(title), string(if (ok) R.string.onboarding_granted else R.string.onboarding_not_granted), string(desc)) {
            if (!ok && perms.isNotEmpty()) app.requestPermissions(perms, denied, granted) { rebuild() }
        }
    }
}
