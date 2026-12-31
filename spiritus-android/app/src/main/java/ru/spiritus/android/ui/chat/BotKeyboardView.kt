package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.themed

/**
 * #708: reply-клавиатура бота на месте системной. Кнопки ряда делят ширину поровну.
 * resize — ряды по 48dp от верха (высоту задаёт слот); иначе ряды растягиваются на всю высоту слота.
 */
class BotKeyboardView(context: Context) : ScrollView(context) {
    var onPress: ((String) -> Unit)? = null
    private var rows: List<List<String>> = emptyList()
    private var resize = false
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(6.dp, 6.dp, 6.dp, 6.dp) }
    private val views = ArrayList<TextView>()

    init {
        isFillViewport = true
        addView(content, LayoutParams(MATCH, WRAP))
        themed { p -> setBackgroundColor(p.chatBg); restyle() }
    }

    fun bind(newRows: List<List<String>>, resize: Boolean) {
        if (newRows == rows && resize == this.resize && views.isNotEmpty()) { restyle(); return }
        rows = newRows; this.resize = resize
        content.removeAllViews(); views.clear()
        newRows.forEachIndexed { ri, row ->
            val rowView = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; minimumHeight = 48.dp }
            row.forEachIndexed { ci, label ->
                val tv = context.textView(null, Type.Tab).apply {
                    gravity = Gravity.CENTER
                    setPadding(8.dp, 6.dp, 8.dp, 6.dp)
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    isClickable = true
                    text = label
                    contentDescription = label
                    setOnClickListener { onPress?.invoke(label) }
                }
                rowView.addView(tv, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (ci > 0) marginStart = 6.dp })
                views += tv
            }
            val lp = if (resize) LinearLayout.LayoutParams(MATCH, 48.dp) else LinearLayout.LayoutParams(MATCH, 0, 1f)
            lp.topMargin = if (ri == 0) 0 else 6.dp
            content.addView(rowView, lp)
        }
        // Без resize ряды делят высоту слота (≥ 48dp каждый); с resize — по содержимому.
        restyle()
    }

    private fun restyle() {
        val p = Theme.palette
        for (tv in views) {
            tv.setTextColor(p.text)
            tv.background = rippleBg(roundRect(p.surf, 10f.dp), 10f.dp, p.ripple)
        }
    }
}
