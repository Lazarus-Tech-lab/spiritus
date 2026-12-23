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
    /** Быстрый ряд (выбранные в настройках, недавние первыми). */
    private val quick: List<String>,
    private val mine: String?,
    private val canReact: Boolean,
    private val items: List<MenuItem>,
    private val onReact: (String) -> Unit,
) : Overlay(context) {
    override val scrimStrong: Boolean get() = true
    private var expanded = false
    private lateinit var strip: LinearLayout
    private lateinit var grid: FlowLayout
    private lateinit var stripScroll: android.widget.HorizontalScrollView
    private lateinit var gridScroll: android.widget.ScrollView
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
            // #261: быстрый ряд листается свайпом вбок; свайп вниз или ⌄ — весь набор сеткой (как в Telegram).
            strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            stripScroll = android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(strip) }
            grid = FlowLayout(context, 2.dp)
            gridScroll = android.widget.ScrollView(context).apply { addView(grid); visibility = View.GONE }
            expandBtn = ImageView(context).apply {
                setImageResource(ru.spiritus.android.R.drawable.ic_chevron_down)
                scaleType = ImageView.ScaleType.CENTER
                background = oval(p.surf)
                imageTintList = android.content.res.ColorStateList.valueOf(p.text)
                contentDescription = context.getString(ru.spiritus.android.R.string.redesign_all_reactions)
                setOnClickListener { setExpanded(!expanded) }
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(stripScroll, LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(expandBtn, LinearLayout.LayoutParams(32.dp, 32.dp).apply { marginStart = 6.dp })
            }
            val stripBox = SwipeBox(context) { down -> setExpanded(down) }.apply {
                orientation = LinearLayout.VERTICAL
                elevation = 8f.dp
                background = roundRect(p.bg, 26f.dp)
                setPadding(8.dp, 4.dp, 8.dp, 4.dp)
                isClickable = true
                addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
                addView(gridScroll, LinearLayout.LayoutParams(MATCH, WRAP))
            }
            fill()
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

    private fun emoji(e: String): TextView = context.textView(e, Type.Body).apply {
        textSize = 25f
        gravity = Gravity.CENTER
        background = if (e == mine) roundRect(Theme.palette.soft, 21f.dp) else rippleBg(null, 21f.dp)
        isClickable = true
        setOnClickListener { dismiss(); onReact(e) }
        contentDescription = e
    }

    private fun fill() {
        strip.removeAllViews()
        for (e in quick) strip.addView(emoji(e), LinearLayout.LayoutParams(40.dp, 42.dp))
        grid.removeAllViews()
        for (e in ru.spiritus.android.ui.ALL_REACTIONS) grid.addView(emoji(e), FrameLayout.LayoutParams(40.dp, 42.dp))
    }

    private fun setExpanded(e: Boolean) {
        if (expanded == e) return
        expanded = e
        expandBtn.animate().rotation(if (e) 180f else 0f).setDuration(150).start()
        gridScroll.visibility = if (e) View.VISIBLE else View.GONE
        (gridScroll.layoutParams as LinearLayout.LayoutParams).height = if (e) minOf(260.dp, grid.let { 7 * 44.dp }) else WRAP
        gridScroll.requestLayout()
    }

    /** Ловит вертикальный свайп по ленте реакций: вниз — раскрыть, вверх — свернуть. */
    @SuppressLint("ViewConstructor")
    private class SwipeBox(context: Context, private val onSwipe: (down: Boolean) -> Unit) : LinearLayout(context) {
        private var y0 = 0f; private var x0 = 0f
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop * 2
        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { y0 = e.y; x0 = e.x }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = e.y - y0; val dx = e.x - x0
                    if (kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f) { onSwipe(dy > 0); y0 = e.y; return true }
                }
            }
            return false
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean = true
    }
}
