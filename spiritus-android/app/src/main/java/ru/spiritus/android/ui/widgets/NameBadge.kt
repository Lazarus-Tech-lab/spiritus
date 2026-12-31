package ru.spiritus.android.ui.widgets

import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.dp

/** #692: значок после имени — робот у бота, галочка у системного аккаунта; [on] = false — без значка. */
fun TextView.setNameBadge(isBot: Boolean, isSystem: Boolean, tint: Int, on: Boolean = true) {
    val res = when {
        !on -> 0
        isSystem -> R.drawable.ic_verified
        isBot -> R.drawable.ic_bot
        else -> 0
    }
    if (res == 0) {
        setCompoundDrawablesRelative(null, null, null, null)
        contentDescription = null
        return
    }
    val d = context.getDrawable(res)!!.mutate().apply { setBounds(0, 0, 16.dp, 16.dp); setTint(tint) }
    setCompoundDrawablesRelative(null, null, d, null)
    compoundDrawablePadding = 4.dp
    contentDescription = context.getString(if (isSystem) R.string.bot_system_label else R.string.bot_label).let { "$text, $it" }
}
