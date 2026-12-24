package ru.spiritus.android.ui.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/** Решение по отпусканию свайпа назад (#213): дальше трети ширины или быстрый жест вправо. */
fun shouldCompleteSwipeBack(offsetPx: Float, widthPx: Float, velocityPxPerSec: Float): Boolean =
    widthPx > 0 && (offsetPx > widthPx / 3f || (velocityPxPerSec > 1200f && offsetPx > widthPx * 0.08f))

/**
 * Стек экранов (#253) — замена самописного backstack на Compose.
 *
 * Новый экран въезжает справа, предыдущий сдвигается влево и затемняется. Верхний экран
 * можно смахнуть вправо пальцем (#213), как в Telegram: жест перехватывается, только когда
 * движение явно горизонтальное и вправо — свайп влево (ответ) и прокрутка не мешают.
 * Под верхним экраном живой предыдущий: после закрытия он не пересоздаётся (#238).
 */
@SuppressLint("ViewConstructor")
class Navigator(context: Context, private val host: ScreenHost) : FrameLayout(context) {

    private val stack = ArrayList<Screen>()
    val screens: List<Screen> get() = stack
    val top: Screen? get() = stack.lastOrNull()

    /** Вызывается после каждого изменения стека (сохранение навигации, планшетные колонки). */
    var onChanged: (() -> Unit)? = null

    /** Виден ли навигатор пользователю (приложение на переднем плане, колонка показана). */
    var active: Boolean = true
        set(value) {
            field = value
            if (value) top?.dispatchShown() else stack.forEach { it.dispatchHidden() }
        }

    private var anim: ValueAnimator? = null
    private val dimPaint = Paint()
    private val durationMs = 260L

    fun push(screen: Screen, animate: Boolean = true) {
        finishAnimation()
        // #302: переход на другой экран — клавиатура предыдущего не остаётся висеть.
        if (top != null) hideKeyboard(this)
        screen.attach(host, this)
        val prev = top
        stack += screen
        val v = screen.view
        if (v.parent == null) { addView(v, LayoutParams(MATCH, MATCH)); v.requestApplyInsetsWhenAttached() }
        if (prev == null || !animate || width == 0) {
            prev?.let { hideBelow(it) }
            if (active) screen.dispatchShown()
            onChanged?.invoke()
            return
        }
        prev.dispatchHidden()
        v.translationX = width.toFloat()
        runAnimation(from = 1f, to = 0f, top = v, below = prev.view) {
            hideBelow(prev)
            if (active) screen.dispatchShown()
        }
        onChanged?.invoke()
    }

    /** Закрыть верхний экран. false — закрывать нечего (корень). */
    fun pop(animate: Boolean = true): Boolean {
        if (stack.size <= 1) return false
        remove(stack.last(), animate)
        return true
    }

    fun remove(screen: Screen, animate: Boolean = true) {
        val idx = stack.indexOf(screen)
        if (idx < 0) return
        // #308: уход с экрана («Назад», жест, закрытие) убирает клавиатуру — как переход вперёд (#302).
        if (idx == stack.lastIndex) hideKeyboard(this)
        finishAnimation()
        val isTop = idx == stack.lastIndex
        stack.removeAt(idx)
        if (!isTop || !animate || width == 0 || stack.isEmpty()) {
            detach(screen)
            if (isTop) top?.let { showBelow(it); if (active) it.dispatchShown() }
            onChanged?.invoke()
            return
        }
        val below = stack.last()
        showBelow(below)
        screen.dispatchHidden()
        val start = screen.view.translationX / width.coerceAtLeast(1)
        runAnimation(from = start, to = 1f, top = screen.view, below = below.view) {
            detach(screen)
            if (active) below.dispatchShown()
        }
        onChanged?.invoke()
    }

    /** Оставить только корень и положить [screen] поверх (или только корень, если null). */
    fun resetTo(screen: Screen?) {
        finishAnimation()
        while (stack.size > 1) detach(stack.removeAt(stack.lastIndex))
        top?.let { showBelow(it) }
        if (screen != null) push(screen, animate = false) else { if (active) top?.dispatchShown(); onChanged?.invoke() }
    }

    /** Заменить весь стек (вход/выход из аккаунта, восстановление навигации). */
    fun replaceAll(screens: List<Screen>) {
        finishAnimation()
        stack.toList().forEach { detach(it) }
        stack.clear()
        screens.forEachIndexed { i, s ->
            s.attach(host, this)
            stack += s
            addView(s.view, LayoutParams(MATCH, MATCH))
            s.view.requestApplyInsetsWhenAttached()
            if (i < screens.lastIndex) s.view.visibility = View.INVISIBLE
        }
        if (active) top?.dispatchShown()
        onChanged?.invoke()
    }

    /** Системная «Назад»: сначала экран сам, потом закрытие верхнего. */
    fun handleBack(): Boolean = top?.onBack() == true || pop()

    fun destroyAll() {
        stack.forEach { it.destroy() }
        stack.clear()
        removeAllViews()
    }

    private fun detach(s: Screen) {
        removeView(s.view)
        s.destroy()
    }

    private fun hideBelow(s: Screen) {
        s.view.visibility = View.INVISIBLE
        s.view.translationX = 0f
    }

    private fun showBelow(s: Screen) {
        s.view.visibility = View.VISIBLE
    }

    // ---------- Анимация ----------

    private var dimView: View? = null
    private var dimAmount = 0f

    private fun runAnimation(from: Float, to: Float, top: View, below: View, end: () -> Unit) {
        below.visibility = View.VISIBLE
        dimView = below
        anim = ValueAnimator.ofFloat(from, to).apply {
            duration = (durationMs * abs(to - from)).toLong().coerceAtLeast(120)
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { setProgress(it.animatedValue as Float, top, below) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    anim = null
                    dimView = null
                    top.translationX = if (to >= 1f) width.toFloat() else 0f
                    below.translationX = 0f
                    invalidate()
                    end()
                }
            })
            start()
        }
    }

    /** progress: 0 — верхний экран на месте, 1 — уехал вправо целиком. */
    private fun setProgress(p: Float, top: View, below: View) {
        val w = width.toFloat()
        top.translationX = w * p
        below.translationX = -w * 0.25f * (1f - p)
        dimAmount = 0.35f * (1f - p)
        invalidate()
    }

    private fun finishAnimation() { anim?.end() }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        val r = super.drawChild(canvas, child, drawingTime)
        if (child === dimView && dimAmount > 0f) {
            dimPaint.color = withAlpha(0xFF000000.toInt(), dimAmount)
            canvas.drawRect(0f, 0f, child.right + child.translationX, height.toFloat(), dimPaint)
        }
        return r
    }

    // ---------- Свайп назад ----------

    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 2
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null
    /** #488: до следующего ACTION_DOWN свайп назад не перехватываем (жест у потомка). */
    private var childOwnsGesture = false

    private fun canSwipe(): Boolean = stack.size > 1 && anim == null && top?.swipeBack == true

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!canSwipe()) {
            // #488: жест начался, когда свайп был недоступен (анимация), — до конца жеста его не берём
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) childOwnsGesture = true
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; dragging = false
                // #488: жест вправо принадлежит потомку под пальцем — решаем здесь, не по скорости
                childOwnsGesture = top?.view?.let { viewOwnsSwipeRight(it, ev.x, ev.y) } == true
                velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (childOwnsGesture) return false
                velocity?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (dx > slop && dx > abs(dy) * 2f) {
                    dragging = true
                    hideKeyboard(this) // #308: свайп назад с открытой клавиатурой — она уезжает сразу
                    downX = ev.x
                    stack[stack.lastIndex - 1].view.visibility = View.VISIBLE
                    dimView = stack[stack.lastIndex - 1].view
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(ev)
        val topScreen = top ?: return false
        val below = stack.getOrNull(stack.lastIndex - 1) ?: return false
        velocity?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val offset = (topScreen.view.translationX + ev.x - downX).coerceIn(0f, width.toFloat())
                downX = ev.x
                setProgress(offset / width, topScreen.view, below.view)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                velocity?.recycle(); velocity = null
                val offset = topScreen.view.translationX
                val progress = offset / width.coerceAtLeast(1)
                if (ev.actionMasked == MotionEvent.ACTION_UP && shouldCompleteSwipeBack(offset, width.toFloat(), vx)) {
                    remove(topScreen)
                } else {
                    runAnimation(progress, 0f, topScreen.view, below.view) { hideBelow(below) }
                }
            }
        }
        return true
    }
}
