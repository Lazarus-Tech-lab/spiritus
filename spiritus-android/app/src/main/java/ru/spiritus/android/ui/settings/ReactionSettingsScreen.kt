package ru.spiritus.android.ui.settings

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.flow.first
import ru.spiritus.android.R
import ru.spiritus.android.ui.ALL_REACTIONS
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.DEFAULT_QUICK_REACTIONS
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.chat.FlowLayout
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.topBar

/**
 * «Реакции» (#261): какие реакции показывать в быстром ряду меню сообщения. Порядок — порядок
 * выбора; недавние из выбранных всё равно идут первыми (#77). Полный набор всегда доступен по ⌄.
 */
class ReactionSettingsScreen : AppScreen() {
    override val dest: Dest get() = Dest.ReactionSettings
    private val chosen = ArrayList<String>()
    private lateinit var grid: FlowLayout
    private lateinit var preview: TextView

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(R.string.redesign_reactions_title), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        scroll.addView(context.vbox {
            pad(16.dp, 8.dp, 16.dp, 24.dp)
            insetsPadding(bottom = true)
            text(string(R.string.redesign_reactions_hint), Type.Preview, MATCH) { color { it.muted } }
            preview = text(null, Type.Body, MATCH) {
                textSize = 26f
                gravity = Gravity.CENTER
                pad(8.dp, 16.dp, 8.dp, 16.dp)
            }
            grid = FlowLayout(context, 6.dp)
            addView(grid, LinearLayout.LayoutParams(MATCH, WRAP))
            button(string(R.string.redesign_reactions_reset), filled = false) { chosen.clear(); chosen.addAll(DEFAULT_QUICK_REACTIONS); save(); render() }
                .also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 20.dp }
        })
        launch {
            chosen.clear()
            chosen.addAll(vm.settings.reactionSet.first().filter { it in ALL_REACTIONS }.ifEmpty { DEFAULT_QUICK_REACTIONS })
            render()
        }
    }

    private fun render() {
        val p = Theme.palette
        preview.text = chosen.joinToString("  ")
        preview.background = roundRect(p.bg, 26f.dp)
        grid.removeAllViews()
        for (e in ALL_REACTIONS) {
            val on = e in chosen
            val tv = context.textView(e, Type.Body).apply {
                textSize = 26f
                gravity = Gravity.CENTER
                background = rippleBg(if (on) roundRect(p.soft, 14f.dp, p.accent, 2.dp) else roundRect(p.bg, 14f.dp), 14f.dp)
                contentDescription = e + if (on) ", " + string(R.string.redesign_selected) else ""
                setOnClickListener {
                    if (on) { if (chosen.size > 3) chosen.remove(e) else app.toast(string(R.string.redesign_reactions_min)) }
                    else chosen.add(e)
                    save(); render()
                }
            }
            grid.addView(tv, LinearLayout.LayoutParams(52.dp, 52.dp))
        }
    }

    private fun save() = launch { vm.settings.setReactionSet(chosen.toList()) }
}
