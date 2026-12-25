package ru.spiritus.android.ui.settings

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.flow.combine
import ru.spiritus.android.R
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow

/** #468: «Звонки» — рингтон входящего (системный пикер, «Без звука» допустим) и вибрация. */
class CallSettingsScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.CallSettings
    override val titleRes: Int get() = R.string.call_settings_title
    private var ringtone: String? = null
    private var vibrate = true
    private var system = false

    private var subscribed = false

    override fun onShown() {
        if (subscribed) return
        subscribed = true
        combine(vm.settings.callRingtone, vm.settings.callVibrate, vm.settings.callSystemIntegration) { r, v, s -> Triple(r, v, s) }.watch { (r, v, s) ->
            ringtone = r; vibrate = v; system = s; rebuild()
        }
    }

    override fun content(col: LinearLayout) {
        col.settingsGroup(null) {
            settingsRow(string(R.string.call_ringtone), ringtoneLabel()) { pickRingtone() }
            switchRow(string(R.string.call_vibrate), checked = vibrate) { v -> launch { vm.settings.setCallVibrate(v) } }
            switchRow(string(R.string.call_system_integration), checked = system) { v -> launch { vm.settings.setCallSystemIntegration(v) } }
        }
    }

    private fun ringtoneLabel(): String = when (val r = ringtone) {
        null -> string(R.string.call_ringtone_default)
        "" -> string(R.string.call_ringtone_silent)
        else -> runCatching { RingtoneManager.getRingtone(context, Uri.parse(r))?.getTitle(context) }.getOrNull()
            ?: string(R.string.call_ringtone_default)
    }

    private fun pickRingtone() {
        val current = ringtone?.takeIf { it.isNotEmpty() }?.let(Uri::parse)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, if (ringtone == "") null else current)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, string(R.string.call_ringtone))
        }
        app.launch(ActivityResultContracts.StartActivityForResult(), intent) { res ->
            if (res.resultCode != Activity.RESULT_OK) return@launch
            val picked: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val value = when (picked) {
                null -> ""                 // «Без звука»
                default -> null            // «По умолчанию»
                else -> picked.toString()
            }
            launch { vm.settings.setCallRingtone(value) }
        }
    }
}
