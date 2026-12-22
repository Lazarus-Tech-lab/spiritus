package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import kotlinx.coroutines.CoroutineScope
import ru.spiritus.android.R
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.imageGridRows
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.AttachmentAspectStore
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.tint
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.loadRemote

fun View.clipRound(radius: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
    }
    clipToOutline = true
}

fun thumbPath(attachmentId: String) = "/api/attachments/$attachmentId/content?variant=thumb"
fun originalPath(attachmentId: String) = "/api/attachments/$attachmentId/content?variant=original"

internal fun decryptWith(key: ByteArray?): ((ByteArray) -> ByteArray?)? = key?.let { k -> { data -> SecretCrypto.decryptFile(k, data) } }

/**
 * Фото вложения: место по пропорциям резервируется заранее (лента не прыгает), пока грузится —
 * прогресс, не загрузилось — значок и повтор по тапу.
 */
@SuppressLint("ViewConstructor")
class PhotoView(context: Context, private val crop: Boolean) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val spinner = ProgressBar(context).apply { themed { p -> indeterminateTintList = android.content.res.ColorStateList.valueOf(p.muted) } }
    private val broken = ImageView(context).apply { setImageResource(R.drawable.ic_retry); scaleType = ImageView.ScaleType.CENTER; tint { it.muted } }
    private var ratio = 4f / 3f
    var maxHeightPx = 420.dp
    private var reload: (() -> Unit)? = null
    private var failed = false

    init {
        bg { it.soft }
        addView(image, LayoutParams(MATCH, MATCH))
        addView(spinner, LayoutParams(28.dp, 28.dp, Gravity.CENTER))
        addView(broken, LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        broken.visible = false
    }

    fun bind(att: AttachmentResponse, key: ByteArray?, scope: CoroutineScope, onClick: () -> Unit, onLong: (() -> Unit)?) {
        setRatio(AttachmentAspectStore.get(context, att.id) ?: (4f / 3f))
        val load = {
            failed = false
            spinner.visible = true
            broken.visible = false
            image.loadRemote(scope, thumbPath(att.id), transform = decryptWith(key), maxSide = if (crop) 640 else 1280) { bmp ->
                spinner.visible = false
                failed = bmp == null
                broken.visible = failed
                if (bmp != null) setRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1))
            }
        }
        reload = load
        load()
        setOnClickListener { if (failed) reload?.invoke() else onClick() }
        if (onLong != null) setOnLongClickListener { onLong(); true }
    }

    private fun setRatio(r: Float) {
        if (r != ratio && r > 0f) { ratio = r; if (!crop) requestLayout() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (crop) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
        var w = MeasureSpec.getSize(widthMeasureSpec)
        var h = (w / ratio).toInt()
        if (h > maxHeightPx) { h = maxHeightPx; w = (h * ratio).toInt().coerceAtLeast(120.dp).coerceAtMost(w) }
        h = h.coerceAtLeast(60.dp)
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }
}

/** Сетка из нескольких фото (#163): строки по [imageGridRows], ячейки квадратные, одиночная верхняя — шире. */
@SuppressLint("ViewConstructor")
class PhotoGrid(context: Context, private val images: List<AttachmentResponse>, key: ByteArray?, scope: CoroutineScope, onClick: (AttachmentResponse) -> Unit, onLong: () -> Unit) : ViewGroup(context) {
    private val rows = imageGridRows(images.size)
    private val gap = 2.dp

    init {
        for (att in images) addView(PhotoView(context, crop = true).apply { clipRound(6f.dp); bind(att, key, scope, { onClick(att) }, onLong) })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        var i = 0
        var h = 0
        for (n in rows) {
            val cw = (w - gap * (n - 1)) / n
            val ch = if (n == 1) cw * 10 / 16 else cw
            repeat(n) { getChildAt(i++).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY)) }
            h += ch + gap
        }
        setMeasuredDimension(w, (h - gap).coerceAtLeast(0))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var i = 0
        var y = 0
        for (n in rows) {
            var x = 0
            var ch = 0
            repeat(n) {
                val c = getChildAt(i++)
                c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
                x += c.measuredWidth + gap
                ch = c.measuredHeight
            }
            y += ch + gap
        }
    }
}
