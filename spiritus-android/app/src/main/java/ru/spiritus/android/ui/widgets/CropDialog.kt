package ru.spiritus.android.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.textView

/**
 * Кадрирование аватарки (замена `CropSquareDialog`, #253): квадратный кадр с круглой маской,
 * сдвиг пальцем и щипок; картинка не может уйти за кадр. Результат — квадрат [outSize]×[outSize].
 */
@SuppressLint("ViewConstructor")
class CropDialog(context: Context, private val source: Bitmap, private val outSize: Int = 640, private val onDone: (Bitmap) -> Unit) : Overlay(context) {
    private lateinit var crop: CropView

    override fun buildContent(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF000000.toInt())
            insetsPadding(top = true, bottom = true)
            isClickable = true
        }
        root.addView(context.textView(context.getString(R.string.redesign_crop_title), Type.Toolbar).apply {
            setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(16.dp, 16.dp, 16.dp, 16.dp)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        crop = CropView(context, source)
        root.addView(crop, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16.dp, 12.dp, 16.dp, 16.dp) }
        row.button(context.getString(R.string.common_cancel), filled = false) { dismiss() }.also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f).apply { marginEnd = 8.dp } }
        row.button(context.getString(R.string.common_done)) { val out = crop.result(outSize); dismiss(); onDone(out) }.also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f) }
        root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        return root
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private class CropView(context: Context, private val bmp: Bitmap) : View(context) {
        private val matrix = Matrix()
        private val frame = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dim = Paint().apply { color = 0x99000000.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f.dp; color = 0xCCFFFFFF.toInt() }
        private var scale = 1f
        private var minScale = 1f
        private var dx = 0f
        private var dy = 0f
        private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val ns = (scale * d.scaleFactor).coerceIn(minScale, minScale * 6)
                val f = ns / scale
                dx = d.focusX - (d.focusX - dx) * f
                dy = d.focusY - (d.focusY - dy) * f
                scale = ns
                clamp(); invalidate()
                return true
            }
        })
        private val mover = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                dx -= distanceX; dy -= distanceY; clamp(); invalidate(); return true
            }
        })

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            val side = minOf(w, h) - 32.dp
            frame.set((w - side) / 2f, (h - side) / 2f, (w + side) / 2f, (h + side) / 2f)
            minScale = maxOf(side / bmp.width.toFloat(), side / bmp.height.toFloat())
            scale = minScale
            dx = frame.centerX() - bmp.width * scale / 2
            dy = frame.centerY() - bmp.height * scale / 2
        }

        private fun clamp() {
            dx = dx.coerceIn(frame.right - bmp.width * scale, frame.left)
            dy = dy.coerceIn(frame.bottom - bmp.height * scale, frame.top)
        }

        override fun onDraw(c: Canvas) {
            matrix.reset(); matrix.postScale(scale, scale); matrix.postTranslate(dx, dy)
            c.drawBitmap(bmp, matrix, paint)
            val path = Path().apply { addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW); addOval(frame, Path.Direction.CCW) }
            c.drawPath(path, dim)
            c.drawOval(frame, ring)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            scaler.onTouchEvent(e)
            if (!scaler.isInProgress) mover.onTouchEvent(e)
            return true
        }

        fun result(size: Int): Bitmap {
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val k = size / frame.width()
            val m = Matrix().apply { postScale(scale, scale); postTranslate(dx - frame.left, dy - frame.top); postScale(k, k) }
            c.drawBitmap(bmp, m, paint)
            return out
        }
    }
}
