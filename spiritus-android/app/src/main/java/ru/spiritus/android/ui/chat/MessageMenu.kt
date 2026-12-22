package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.menuRow
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.sortedQuickReactions

/** Реакции меню сообщения в порядке макета: 7 быстрых, по ⌄ — ещё 7. */
val MENU_REACTIONS = listOf("❤️", "👍", "👎", "🔥", "🥰", "👏", "😁", "🤔", "🤯", "😢", "🎉", "🤩", "😂", "😮")

/**
 * Меню сообщения (макет §2.3 / §2.11): затемнение 55%, над пузырём лента реакций (радиус 26, тень),
 * сам пузырь «поднят» над затемнением, под ним карточка действий 250 dp. Тап по реакции, действию
 * или затемнению закрывает меню.
 */
@SuppressLint("ViewConstructor")
class MessageMenu(
    context: Context,
    private val anchor: View,
    private val recents: List<String>,
    private val mine: String?,
    private val canReact: Boolean,
    private val items: List<MenuItem>,
    private val onReact: (String) -> Unit,
) : Overlay(context) {
    override val scrimStrong: Boolean get() = true
    private var expanded = false
    private lateinit var strip: FlowLayout
    private lateinit var expandBtn: ImageView

    override fun buildContent(): View {
        val p = Theme.palette
        val loc = IntArray(2).also { anchor.getLocationInWindow(it) }
        val dm = context.resources.displayMetrics
        val root = FrameLayout(context)

        // «Поднятая» копия пузыря — снимок реального View на его месте.
        val snapshot = runCatching {
            Bitmap.createBitmap(anchor.width.coerceAtLeast(1), anchor.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { anchor.draw(Canvas(it)) }
        }.getOrNull()
        val bubble = ImageView(context).apply { setImageBitmap(snapshot); isClickable = true }
        root.addView(bubble, FrameLayout.LayoutParams(anchor.width, anchor.height).apply { leftMargin = loc[0]; topMargin = loc[1] })

        val reactionsH = 50.dp
        val cardH = items.size * 46.dp + 12.dp
        val spaceAbove = loc[1] - 24.dp
        val spaceBelow = dm.heightPixels - (loc[1] + anchor.height) - 24.dp
        val isRtlSide = loc[0] + anchor.width / 2 > dm.widthPixels / 2

        if (canReact) {
            strip = FlowLayout(context, 2.dp)
            val stripBox = FrameLayout(context).apply {
                elevation = 8f.dp
                background = roundRect(p.bg, 26f.dp)
                setPadding(8.dp, 4.dp, 8.dp, 4.dp)
                isClickable = true
                addView(strip, FrameLayout.LayoutParams(WRAP, WRAP))
            }
            expandBtn = ImageView(context).apply {
                setImageResource(ru.spiritus.android.R.drawable.ic_chevron_down)
                scaleType = ImageView.ScaleType.CENTER
                background = oval(p.surf)
                imageTintList = android.content.res.ColorStateList.valueOf(p.text)
                contentDescription = context.getString(ru.spiritus.android.R.string.redesign_all_reactions)
                setOnClickListener { expanded = !expanded; fillStrip() }
            }
            fillStrip()
            val w = 356.dp.coerceAtMost(dm.widthPixels - 28.dp)
            val top = if (spaceAbove >= reactionsH) loc[1] - reactionsH - 8.dp else (loc[1] + anchor.height + 8.dp)
            val left = if (isRtlSide) (loc[0] + anchor.width - w).coerceAtLeast(14.dp) else loc[0].coerceAtMost(dm.widthPixels - w - 14.dp).coerceAtLeast(14.dp)
            root.addView(stripBox, FrameLayout.LayoutParams(w, WRAP).apply { leftMargin = left; topMargin = top.coerceAtLeast(24.dp) })
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 8f.dp
            background = roundRect(p.bg, 16f.dp)
            setPadding(0, 6.dp, 0, 6.dp)
            isClickable = true
            for (item in items) addView(menuRow(context, item, 46.dp, 21.dp, Type.Menu) { dismiss(); item.action() }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val cardTop = when {
            spaceBelow >= cardH + 8.dp -> loc[1] + anchor.height + 8.dp
            spaceAbove >= cardH + reactionsH + 16.dp -> loc[1] - cardH - (if (canReact) reactionsH + 16.dp else 8.dp)
            else -> (dm.heightPixels - cardH - 24.dp).coerceAtLeast(24.dp)
        }
        val cardLeft = if (isRtlSide) (loc[0] + anchor.width - 250.dp).coerceAtLeast(14.dp) else loc[0].coerceAtMost(dm.widthPixels - 250.dp - 14.dp).coerceAtLeast(14.dp)
        root.addView(card, FrameLayout.LayoutParams(250.dp, WRAP).apply { leftMargin = cardLeft; topMargin = cardTop })
        return root
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private fun fillStrip() {
        strip.removeAllViews()
        val all = sortedQuickReactions(recents, MENU_REACTIONS)
        val shown = if (expanded) all else all.take(7)
        for (e in shown) {
            val tv: TextView = context.textView(e, Type.Body).apply {
                textSize = 25f
                gravity = Gravity.CENTER
                background = if (e == mine) roundRect(Theme.palette.soft, 21f.dp) else rippleBg(null, 21f.dp)
                isClickable = true
                setOnClickListener { dismiss(); onReact(e) }
                contentDescription = e
            }
            strip.addView(tv, FrameLayout.LayoutParams(40.dp, 42.dp))
        }
        (expandBtn.parent as? android.view.ViewGroup)?.removeView(expandBtn)
        expandBtn.rotation = if (expanded) 180f else 0f
        strip.addView(expandBtn, FrameLayout.LayoutParams(32.dp, 32.dp))
        strip.requestLayout()
    }
}
