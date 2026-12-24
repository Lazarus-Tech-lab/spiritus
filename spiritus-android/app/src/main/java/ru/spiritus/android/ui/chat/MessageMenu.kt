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
    /** #509: актуальный View сообщения в ленте (после обновления модели он может смениться). */
    private val liveAnchor: (() -> View?)? = null,
    private val onReact: (String) -> Unit,
) : Overlay(context) {
    override val scrimStrong: Boolean get() = android.os.Build.VERSION.SDK_INT < 31
    override val blurBehind: Boolean get() = true
    private var expanded = false
    private lateinit var strip: LinearLayout
    private lateinit var grid: FlowLayout
    private lateinit var stripScroll: android.widget.HorizontalScrollView
    private lateinit var gridScroll: android.widget.ScrollView
    private lateinit var expandBtn: ImageView
    // #295: части меню для анимации появления/исчезновения.
    private lateinit var bubbleView: View
    private var stripView: View? = null
    private lateinit var cardView: View
    private var stripAbove = true
    private var cardBelow = true
    private var rightSide = false

    override fun buildContent(): View {
        val p = Theme.palette
        // #260: координаты — относительно корня оверлея, высота — корня, а не экрана.
        val dm = context.resources.displayMetrics
        val hostRoot = host.rootView
        val rl = IntArray(2).also { hostRoot.getLocationInWindow(it) }
        val al = IntArray(2).also { anchor.getLocationInWindow(it) }
        val loc = intArrayOf(al[0] - rl[0], al[1] - rl[1])
        val viewportW = hostRoot.width.takeIf { it > 0 } ?: dm.widthPixels
        val viewportH = hostRoot.height.takeIf { it > 0 } ?: dm.heightPixels
        // #295: тап по свободному месту закрывает меню (раньше корень забирал тап себе).
        val root = FrameLayout(context).apply { setOnClickListener { dismiss() } }

        // «Поднятая» копия пузыря — снимок реального View на его месте.
        val snapshot = runCatching {
            Bitmap.createBitmap(anchor.width.coerceAtLeast(1), anchor.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { anchor.draw(Canvas(it)) }
        }.getOrNull()
        // Тап по самому сообщению тоже закрывает меню.
        val bubble = ImageView(context).apply { setImageBitmap(snapshot); scaleType = ImageView.ScaleType.FIT_XY; setOnClickListener { dismiss() } }
        bubbleView = bubble
        root.addView(bubble, FrameLayout.LayoutParams(anchor.width, anchor.height).apply { leftMargin = loc[0]; topMargin = loc[1] })

        val reactionsH = 50.dp
        val cardH = items.size * 46.dp + 12.dp
        val place = menuLayout(loc[1], loc[1] + anchor.height, viewportH, reactionsH, cardH, canReact, 8.dp, 24.dp, 24.dp)
        // Снимок обрезан видимой областью.
        if (place.clipTop > loc[1] || place.clipBottom < loc[1] + anchor.height) {
            bubble.clipBounds = android.graphics.Rect(0, place.clipTop - loc[1], anchor.width, place.clipBottom - loc[1])
        }
        val isRtlSide = loc[0] + anchor.width / 2 > viewportW / 2
        rightSide = isRtlSide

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
                // #509: полоса и сетка — поверх карточки действий (у той elevation 8).
                elevation = 16f.dp
                background = roundRect(p.bg, 26f.dp)
                setPadding(8.dp, 4.dp, 8.dp, 4.dp)
                isClickable = true
                addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
                addView(gridScroll, LinearLayout.LayoutParams(MATCH, WRAP))
            }
            fill()
            val w = 356.dp.coerceAtMost(viewportW - 28.dp)
            val top = place.stripTop ?: 24.dp
            val left = if (isRtlSide) (loc[0] + anchor.width - w).coerceAtLeast(14.dp) else loc[0].coerceAtMost(viewportW - w - 14.dp).coerceAtLeast(14.dp)
            root.addView(stripBox, FrameLayout.LayoutParams(w, WRAP).apply { leftMargin = left; topMargin = top })
            stripView = stripBox
            stripAbove = top < loc[1] + anchor.height / 2
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 8f.dp
            background = roundRect(p.bg, 16f.dp)
            setPadding(0, 6.dp, 0, 6.dp)
            isClickable = true
            for (item in items) addView(menuRow(context, item, 46.dp, 21.dp, Type.Menu) { dismiss(); item.action() }, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val cardTop = place.cardTop
        val cardLeft = if (isRtlSide) (loc[0] + anchor.width - 250.dp).coerceAtLeast(14.dp) else loc[0].coerceAtMost(viewportW - 250.dp - 14.dp).coerceAtLeast(14.dp)
        root.addView(card, FrameLayout.LayoutParams(250.dp, WRAP).apply { leftMargin = cardLeft; topMargin = cardTop })
        cardView = card
        cardBelow = cardTop >= loc[1] + anchor.height / 2
        return root
    }

    /**
     * #509: перерисовать выделенную копию по актуальному View сообщения (реакции других, правка).
     * Позиция (левый верх) не меняется, меняется только размер снимка.
     */
    fun refresh() {
        // Сообщение ушло из видимой области (View мог достаться другому) — копию не трогаем.
        val src = if (liveAnchor != null) liveAnchor.invoke() ?: return else anchor
        if (!src.isAttachedToWindow || src.width <= 0 || src.height <= 0 || !::bubbleView.isInitialized) return
        val bmp = runCatching {
            Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888).also { src.draw(Canvas(it)) }
        }.getOrNull() ?: return
        val iv = bubbleView as ImageView
        iv.setImageBitmap(bmp)
        iv.clipBounds = null // обрезка по старой высоте уже неверна
        val lp = iv.layoutParams as FrameLayout.LayoutParams
        if (lp.width != src.width || lp.height != src.height) {
            lp.width = src.width; lp.height = src.height
            iv.layoutParams = lp
        }
    }

    // ---------- #295: анимация ----------

    /** Сообщение чуть крупнее поверх чата — лента под меню не сдвигается. */
    private val liftScale = 1.02f

    /** Точка роста панели — со стороны сообщения: реакции над ним растут вверх, карточка под ним — вниз. */
    private fun View.pivotTowardsMessage(grows: Boolean, fromBottom: Boolean) {
        if (!grows) return
        pivotX = if (rightSide) width.toFloat() else 0f
        pivotY = if (fromBottom) height.toFloat() else 0f
    }

    override fun animateIn() {
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(180).setListener(null).start()
        bubbleView.post {
            bubbleView.animate().scaleX(liftScale).scaleY(liftScale).setDuration(220)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        for ((v, fromBottom) in listOfNotNull(stripView?.let { it to stripAbove }, cardView to !cardBelow)) {
            v.alpha = 0f
            v.scaleX = 0.85f; v.scaleY = 0.85f
            v.post {
                v.pivotTowardsMessage(true, fromBottom)
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setStartDelay(30)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
    }

    override fun animateOut(end: () -> Unit) {
        for ((v, fromBottom) in listOfNotNull(stripView?.let { it to stripAbove }, cardView to !cardBelow)) {
            v.pivotTowardsMessage(true, fromBottom)
            v.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setStartDelay(0).setDuration(130)
                .setInterpolator(android.view.animation.AccelerateInterpolator()).start()
        }
        bubbleView.animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        view.animate().alpha(0f).setDuration(160).setListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) { end() }
        }).start()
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
        if (e) stripView?.bringToFront()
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
