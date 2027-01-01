package ru.spiritus.android.ui.settings

import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.widgets.settingsGroup

/** #704: «Сменить пароль» — текущий, новый, повтор; остальные сеансы сервер отзывает. */
class ChangePasswordScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.ChangePassword
    override val titleRes: Int get() = R.string.change_password_title
    private var busy = false

    override fun content(col: LinearLayout) {
        lateinit var cur: EditText
        lateinit var new: EditText
        lateinit var rep: EditText
        col.settingsGroup(null) {
            cur = add(textField(context, string(R.string.change_password_current), password = true), MATCH, 48.dp) { margins(start = 18.dp, end = 18.dp, top = 4.dp) }
            new = add(textField(context, string(R.string.change_password_new), password = true), MATCH, 48.dp) { margins(start = 18.dp, end = 18.dp, top = 8.dp) }
            rep = add(textField(context, string(R.string.change_password_repeat), password = true), MATCH, 48.dp) { margins(start = 18.dp, end = 18.dp, top = 8.dp) }
            text(string(R.string.change_password_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(18.dp, 6.dp, 18.dp, 8.dp) }
        }
        val btn = col.button(string(R.string.change_password_save)) {
            val c = cur.text.toString(); val n = new.text.toString(); val r = rep.text.toString()
            if (busy || !ChangePasswordLogic.canSubmit(c, n, r)) return@button
            busy = true
            launch {
                runCatching { vm.api.changePassword(c, n) }
                    .onSuccess { app.toast(string(R.string.change_password_done)); close() }
                    .onFailure { app.toast(apiErrorText(context, it)) }
                busy = false
            }
        }
        val watcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val ok = ChangePasswordLogic.canSubmit(cur.text.toString(), new.text.toString(), rep.text.toString())
                btn.isEnabled = ok; btn.alpha = if (ok) 1f else 0.5f
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        cur.addTextChangedListener(watcher); new.addTextChangedListener(watcher); rep.addTextChangedListener(watcher)
        watcher.afterTextChanged(null)
    }
}
