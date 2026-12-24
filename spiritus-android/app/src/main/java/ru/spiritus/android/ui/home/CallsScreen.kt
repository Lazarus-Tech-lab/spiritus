package ru.spiritus.android.ui.home

import android.view.View
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.topBar

/** #528: «Звонки» — раздел профиля (вместо вкладки #471): шапка с «←» и история на базе [CallsPane]. */
class CallsScreen : AppScreen() {
    override val dest: Dest get() = Dest.Calls
    private var pane: CallsPane? = null

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(context.getString(R.string.calls_title), onBack = { close() })
        val p = CallsPane(this@CallsScreen, tablet = false, withTitle = false)
        pane = p
        addView(p.view, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    override fun onShown() { pane?.bind() }
}
