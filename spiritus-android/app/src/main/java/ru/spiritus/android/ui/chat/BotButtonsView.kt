package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.core.BotButton
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha

/**
 * #692: inline-кнопки бота под сообщением: ряды по `inline_keyboard`, кнопки ряда делят ширину поровну.
 * Вьюхи переиспользуются: при том же наборе кнопок bind только перекрашивает (горячий путь ленты).
 * Нажатие callback-кнопки: [onPress] получает «готово» — до него на кнопке индикатор ожидания.
 */
class BotButtonsView(context: Context) : LinearLayout(context) {
    var onPress: ((BotButton, () -> Unit) -> Unit)? = null
    private var rows: List<List<BotButton>> = emptyList()
    private val views = ArrayList<Pair<BotButton, TextView>>()
    private var pending: BotButton? = null

    init { orientation = VERTICAL }

    /** Кнопки, у которых сейчас идёт запрос (для снимка и повторной привязки той же строки). */
    fun setPending(b: BotButton?) { pending = b; restyle() }

    fun bind(newRows: List<List<BotButton>>) {
        if (newRows.isEmpty()) { visibility = View.GONE; return }
        visibility = View.VISIBLE
        if (newRows != rows) {
            rows = newRows
            pending = null
            rebuild()
        }
        restyle()
    }

    private fun rebuild() {
        removeAllViews(); views.clear()
        rows.forEachIndexed { ri, row ->
            val rowView = LinearLayout(context).apply { orientation = HORIZONTAL }
            row.forEachIndexed { ci, b ->
                val tv = context.textView(null, Type.Tab).apply {
                    gravity = Gravity.CENTER
                    minHeight = 36.dp
                    setPadding(8.dp, 6.dp, 8.dp, 6.dp)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    isClickable = true
                }
                tv.setOnClickListener {
                    if (!b.active || pending != null) return@setOnClickListener
                    pending = b; restyle()
                    onPress?.invoke(b) { if (pending == b) { pending = null; restyle() } } ?: run { pending = null; restyle() }
                }
                rowView.addView(tv, LayoutParams(0, WRAP, 1f).apply { if (ci > 0) marginStart = 4.dp })
                views += b to tv
            }
            addView(rowView, LayoutParams(LayoutParams.MATCH_PARENT, WRAP).apply { topMargin = if (ri == 0) 6.dp else 4.dp })
        }
    }

    private fun restyle() {
        val p = Theme.palette
        for ((b, tv) in views) {
            val busy = pending == b
            tv.text = when {
                busy -> "…"
                b is BotButton.Url -> b.text + " ↗"
                else -> b.text
            }
            tv.setTextColor(if (b.active) p.link else withAlpha(p.muted, 0.8f))
            tv.background = rippleBg(roundRect(withAlpha(p.accent, if (b.active) 0.14f else 0.06f), 12f.dp), 12f.dp, p.ripple)
            tv.alpha = if (pending != null && !busy) 0.6f else 1f
            tv.contentDescription = b.text
        }
    }
}
