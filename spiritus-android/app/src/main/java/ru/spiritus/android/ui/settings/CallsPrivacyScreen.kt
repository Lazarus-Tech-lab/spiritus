package ru.spiritus.android.ui.settings

import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.normalizeCallsPrivacy
import ru.spiritus.android.ui.widgets.settingsGroup

/** #471: «Кто может мне звонить» — все / контакты / никто (по умолчанию контакты). Сохраняется сразу, на сервере. */
class CallsPrivacyScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.CallsPrivacy
    override val titleRes: Int get() = R.string.privacy_calls_title

    private var mode: String? = null
    private var loaded = false

    override fun content(col: LinearLayout) {
        if (!loaded) {
            loaded = true
            launch {
                runCatching { vm.api.callsPrivacy() }.onSuccess { mode = normalizeCallsPrivacy(it.mode) }.onFailure { app.toast(apiErrorText(context, it)) }
                rebuild()
            }
        }
        val m = mode ?: return
        col.settingsGroup(string(R.string.privacy_calls_who)) {
            radio(string(R.string.privacy_everybody), m == "EVERYONE") { save("EVERYONE") }
            radio(string(R.string.privacy_calls_contacts), m == "CONTACTS") { save("CONTACTS") }
            radio(string(R.string.privacy_nobody), m == "NOBODY") { save("NOBODY") }
            // #525: подсказка про «остальные не дозвонятся» — только для «Контакты»/«Никто»; при «Все» её нет.
            if (m != "EVERYONE") text(string(R.string.privacy_calls_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 4.dp, 18.dp, 10.dp) }
        }
    }

    private fun save(newMode: String) {
        val old = mode
        if (old == newMode) return
        mode = newMode; rebuild()
        launch {
            runCatching { vm.api.setCallsPrivacy(newMode) }
                .onSuccess { mode = normalizeCallsPrivacy(it.mode); rebuild() }
                .onFailure { mode = old; rebuild(); app.toast(apiErrorText(context, it)) }
        }
    }
}
