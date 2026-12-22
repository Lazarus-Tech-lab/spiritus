package ru.spiritus.android.ui.widgets

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight

/**
 * Шапка вложенного экрана по макету #253 (§2.6): «←» 48×48, заголовок 20/700, справа — действия.
 * Отступ под строку состояния — внутри. [divider] — граница 1 dp снизу.
 */
fun LinearLayout.topBar(
    title: CharSequence,
    onBack: (() -> Unit)?,
    divider: Boolean = false,
    actions: LinearLayout.() -> Unit = {},
): TextView {
    lateinit var t: TextView
    vbox {
        insetsPadding(top = true)
        bg { it.bg }
        hbox {
            minimumHeight = 56.dp
            pad(4.dp, 0, 4.dp, 0)
            if (onBack != null) iconButton(R.drawable.ic_back, context.getString(R.string.common_back), { it.text }) { onBack() }
            else add(View(context), 16.dp, 1)
            t = text(title, Type.Dialog) { singleLine(); weight = 1f; margins(start = 4.dp) }
            actions()
        }
        if (divider) add(View(context), MATCH, 1) { bg { it.line } }
    }
    return t
}
