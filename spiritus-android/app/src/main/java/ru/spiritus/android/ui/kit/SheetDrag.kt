package ru.spiritus.android.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * #307: свайп вниз закрывает нижний лист. Жест перехватывается, только если содержимое под пальцем
 * уже у верха (сетка медиа, список, ScrollView) — иначе прокручивается оно. Отпустили дальше ¼ высоты
 * или бросили вниз — [onDismiss], иначе лист возвращается.
 */
@SuppressLint("ViewConstructor")
class SheetDragFrame(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var blocked = false
    private var velocity: VelocityTracker? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; dragging = false
                // Под пальцем есть что прокручивать вверх — жест его.
                blocked = canScrollUpAt(this, ev.x, ev.y)
                velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(ev)
                val dy = ev.rawY - downY
                val dx = ev.rawX - downX
                if (!blocked && dy > slop && dy > abs(dx) * 1.5f) {
                    dragging = true
                    downY = ev.rawY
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
        velocity?.addMovement(ev)
        val dy = (ev.rawY - downY).coerceAtLeast(0f)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> translationY = dy
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                velocity?.computeCurrentVelocity(1000)
                val vy = velocity?.yVelocity ?: 0f
                velocity?.recycle(); velocity = null
                if (ev.actionMasked == MotionEvent.ACTION_UP && shouldDismissSheet(dy, height.toFloat(), vy)) onDismiss()
                else animate().translationY(0f).setDuration(160).start()
            }
        }
        return true
    }

    companion object {
        /** Есть ли под точкой ([x], [y] — в координатах [root]) вид, который ещё прокручивается вверх. */
        fun canScrollUpAt(root: View, x: Float, y: Float): Boolean {
            if (root.canScrollVertically(-1)) return true
            if (root !is ViewGroup) return false
            for (i in root.childCount - 1 downTo 0) {
                val c = root.getChildAt(i)
                if (c.visibility != View.VISIBLE) continue
                val cx = x + root.scrollX - c.left
                val cy = y + root.scrollY - c.top
                if (cx < 0 || cy < 0 || cx > c.width || cy > c.height) continue
                return canScrollUpAt(c, cx - c.translationX, cy - c.translationY)
            }
            return false
        }
    }
}

/** #307: закрыть лист — протащили дальше ¼ высоты или бросили вниз быстрее 1200 px/с. */
fun shouldDismissSheet(offsetPx: Float, heightPx: Float, velocityPxPerSec: Float): Boolean =
    offsetPx > heightPx / 4f || (velocityPxPerSec > 1200f && offsetPx > 0f)
