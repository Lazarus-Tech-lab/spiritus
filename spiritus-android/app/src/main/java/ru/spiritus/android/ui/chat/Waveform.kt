package ru.spiritus.android.ui.chat

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.withAlpha

/**
 * Столбики волны голосового. [progress] 0..1 — закрашенная доля. [alignEnd] — показывать последние
 * столбики (живая запись бежит справа налево). [onSeek] — перемотка тапом и свайпом (#136).
 */
@SuppressLint("ViewConstructor")
open class WaveformView(context: Context, private val alignEnd: Boolean = false) : View(context) {
    var levels: List<Float> = emptyList()
        set(value) { field = value; invalidate() }
    var progress = 0f
        set(value) { if (field != value) { field = value; invalidate() } }
    var activeColor = 0
        set(value) { field = value; invalidate() }
    var inactiveColor = 0
        set(value) { field = value; invalidate() }
    var onSeek: ((Float) -> Unit)? = null

    protected var scrub: Float? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width - paddingLeft - paddingRight
        val hAll = height - paddingTop - paddingBottom
        val bw = 3f.dp
        val gap = 2f.dp
        val step = bw + gap
        val count = max(1, ((w + gap) / step).toInt())
        val bars: List<Float> = if (alignEnd) {
            val tail = levels.takeLast(count)
            List(count - tail.size) { 0f } + tail
        } else {
            val r = WaveformCodec.resample(levels, count)
            // Короткую запись растягиваем на всю ширину.
            if (r.isEmpty()) List(count) { 0f } else List(count) { i -> r[(i * r.size / count).coerceIn(0, r.lastIndex)] }
        }
        val shown = scrub ?: progress
        bars.forEachIndexed { i, level ->
            val h = max(2f.dp, level.coerceIn(0f, 1f) * hAll)
            val x = paddingLeft + i * step
            val y = paddingTop + (hAll - h) / 2
            paint.color = if ((i + 0.5f) / count <= shown) activeColor else inactiveColor
            canvas.drawRoundRect(x, y, x + bw, y + h, bw / 2, bw / 2, paint)
        }
    }

    private var downX = 0f
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val seek = onSeek ?: return super.onTouchEvent(e)
        val f = (e.x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; dragging = false; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > 8.dp) dragging = true
                if (dragging) { scrub = f; invalidate() }
            }
            MotionEvent.ACTION_UP -> { scrub = null; seek(f); invalidate() }
            MotionEvent.ACTION_CANCEL -> { scrub = null; invalidate() }
        }
        return true
    }
}

/** Волна с ручками обрезки (предпрослушивание голосового). */
class TrimWaveformView(context: Context) : WaveformView(context) {
    var start = 0f
        set(value) { field = value; invalidate() }
    var end = 1f
        set(value) { field = value; invalidate() }
    var onTrim: (Float, Float) -> Unit = { _, _ -> }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var grab = 0

    init {
        progress = 1f
        setPadding(14.dp, 6.dp, 14.dp, 6.dp)
        themed { activeColor = it.accent; inactiveColor = it.accent }
    }

    private fun xOf(f: Float) = 9.dp + f * (width - 18.dp)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pal = Theme.palette
        p.color = withAlpha(pal.surf, 0.7f)
        canvas.drawRect(0f, 0f, xOf(start), height.toFloat(), p)
        canvas.drawRect(xOf(end), 0f, width.toFloat(), height.toFloat(), p)
        p.color = pal.accent
        for (f in floatArrayOf(start, end)) canvas.drawRoundRect(xOf(f) - 4.dp, 0f, xOf(f) + 4.dp, height.toFloat(), 4f.dp, 4f.dp, p)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val f = ((e.x - 9.dp) / (width - 18.dp).coerceAtLeast(1)).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                grab = if (abs(f - start) <= abs(f - end)) 1 else 2
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (grab == 1) start = f.coerceIn(0f, (end - 0.03f).coerceAtLeast(0f)) else end = f.coerceIn((start + 0.03f).coerceAtMost(1f), 1f)
                onTrim(start, end)
            }
        }
        return true
    }
}

/** Пульсирующая красная точка — «идёт запись». */
class RecordingDotView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anim = ObjectAnimator.ofFloat(this, ALPHA, 1f, 0.2f).apply {
        duration = 600
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = Theme.palette.danger
        canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, paint)
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
}
