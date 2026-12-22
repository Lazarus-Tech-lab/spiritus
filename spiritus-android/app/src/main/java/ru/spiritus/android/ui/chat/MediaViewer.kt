package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Bitmap
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.weight

/** Просмотр фото: листание, щипок и двойной тап, свайп вниз закрывает, тап прячет панель. */
object MediaViewer {
    fun show(screen: AppScreen, images: List<AttachmentResponse>, index: Int, key: ByteArray?) {
        if (images.isNotEmpty()) screen.app.overlays.show(ViewerOverlay(screen, images, index.coerceIn(0, images.lastIndex), key, null))
    }

    /** Аватарка во весь экран (публичный адрес, без авторизации). */
    fun showAvatar(screen: AppScreen, url: String) = screen.app.overlays.show(ViewerOverlay(screen, emptyList(), 0, null, url))
}

@SuppressLint("ViewConstructor")
private class ViewerOverlay(
    private val screen: AppScreen, private val images: List<AttachmentResponse>, private val start: Int,
    private val key: ByteArray?, private val url: String?,
) : Overlay(screen.context) {
    private var index = start
    private lateinit var bar: LinearLayout
    private lateinit var counter: TextView
    private var saving = false

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    override fun buildContent(): View = FrameLayout(context).apply {
        setBackgroundColor(Color.BLACK)
        val lm = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
        val pages = RecyclerView(context).apply {
            layoutManager = lm
            adapter = Pages(this@apply)
            PagerSnapHelper().attachToRecyclerView(this)
            scrollToPosition(start)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val i = lm.findFirstCompletelyVisibleItemPosition()
                    if (i >= 0) { index = i; renderCounter() }
                }
            })
        }
        addView(pages, FrameLayout.LayoutParams(MATCH, MATCH))
        bar = hbox(MATCH, WRAP) {
            setBackgroundColor(0x66000000)
            insetsPadding(top = true, bottom = false)
            iconButton(R.drawable.ic_close, context.getString(R.string.common_close), { Color.WHITE }) { dismiss() }
            counter = text("", Type.Toolbar, 0) { weight = 1f; gravity = Gravity.CENTER; color { Color.WHITE } }
            val save = iconButton(R.drawable.ic_download, context.getString(R.string.media_save), { Color.WHITE }) { save() }
            if (images.isEmpty()) save.visibility = View.INVISIBLE
        }
        renderCounter()
    }

    private fun renderCounter() { counter.text = if (images.size > 1) "${index + 1} / ${images.size}" else "" }

    private fun save() {
        val att = images.getOrNull(index) ?: return
        if (saving) return
        saving = true
        screen.launch {
            val ok = runCatching { saveAttachmentToDevice(context, screen.vm, att, key) }.getOrDefault(false)
            saving = false
            screen.app.toast(context.getString(if (ok) R.string.media_saved else R.string.media_save_failed))
        }
    }

    private inner class Page(val frame: FrameLayout) : RecyclerView.ViewHolder(frame) {
        val image = ZoomImageView(context, onTap = { bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE },
            onDrag = { dy -> frame.translationY = dy; view.getChildAt(0).background?.alpha = (255 * (1f - abs(dy) / frame.height.coerceAtLeast(1))).toInt().coerceIn(60, 255) },
            onDrop = { dy ->
                if (abs(dy) > 120.dp) dismiss()
                else { frame.animate().translationY(0f).setDuration(150).start(); view.getChildAt(0).background?.alpha = 255 }
            })
        val over = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        var job: Job? = null

        init {
            frame.layoutParams = RecyclerView.LayoutParams(MATCH, MATCH)
            frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
            frame.addView(over, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }

        fun bind(att: AttachmentResponse?) {
            job?.cancel()
            frame.translationY = 0f
            image.setBitmap(null)
            if (att == null) { load({ Images.load(context, url!!, authenticated = false) }) { bind(null) }; return }
            spinner()
            job = screen.launch {
                Images.load(context, thumbPath(att.id), transform = decryptWith(key), maxSide = 1280)?.let { image.setBitmap(it) }
                val allowed = screen.vm.settings.autoDownload.first().allows(MediaKind.PHOTO, att.sizeBytes, NetworkInfo.isWifi(context))
                if (allowed) original(att) else button("${context.getString(R.string.action_download)} · ${formatFileSize(att.sizeBytes)}") { original(att) }
            }
        }

        private fun original(att: AttachmentResponse) {
            load({ Images.load(context, originalPath(att.id), transform = decryptWith(key), maxSide = 4096) }) { original(att) }
        }

        private fun load(get: suspend () -> Bitmap?, retry: () -> Unit) {
            spinner()
            job = screen.launch {
                val bmp = get()
                over.removeAllViews()
                if (bmp != null) image.setBitmap(bmp) else button(context.getString(R.string.common_retry), retry)
            }
        }

        private fun spinner() {
            over.removeAllViews()
            over.addView(ProgressBar(context).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE) }, LinearLayout.LayoutParams(40.dp, 40.dp))
        }

        private fun button(label: String, onClick: () -> Unit) {
            over.removeAllViews()
            over.text(label, Type.Strong) {
                color { Color.WHITE }
                pad(18.dp, 12.dp)
                background = ru.spiritus.android.ui.kit.roundRect(0x99000000.toInt(), 20f.dp)
                setOnClickListener { onClick() }
            }
        }
    }

    private inner class Pages(val rv: RecyclerView) : RecyclerView.Adapter<Page>() {
        override fun getItemCount() = if (url != null) 1 else images.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Page(FrameLayout(context))
        override fun onBindViewHolder(holder: Page, position: Int) = holder.bind(images.getOrNull(position))
        override fun onViewRecycled(holder: Page) { holder.job?.cancel(); holder.image.setBitmap(null) }
    }
}

/** Картинка с масштабом 1..5 и перетаскиванием; в масштабе 1 вертикальный жест отдаётся наружу. */
@SuppressLint("ViewConstructor")
class ZoomImageView(context: Context, private val onTap: () -> Unit, private val onDrag: (Float) -> Unit, private val onDrop: (Float) -> Unit) : ImageView(context) {
    private var bmp: Bitmap? = null
    private var zoom = 1f
    private var tx = 0f
    private var ty = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var pulling = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init { scaleType = ScaleType.MATRIX }

    fun setBitmap(b: Bitmap?) {
        // Оригинал поверх миниатюры не сбивает уже выбранный масштаб.
        if (b == null) { zoom = 1f; tx = 0f; ty = 0f }
        bmp = b
        setImageBitmap(b)
        apply()
    }

    private fun apply() {
        val b = bmp ?: return
        if (width == 0) return
        val fit = minOf(width.toFloat() / b.width, height.toFloat() / b.height)
        val k = fit * zoom
        val w = b.width * k
        val h = b.height * k
        tx = tx.coerceIn(-maxOf(0f, (w - width) / 2), maxOf(0f, (w - width) / 2))
        ty = ty.coerceIn(-maxOf(0f, (h - height) / 2), maxOf(0f, (h - height) / 2))
        imageMatrix = Matrix().apply { setScale(k, k); postTranslate((width - w) / 2 + tx, (height - h) / 2 + ty) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); apply() }

    private fun zoomTo(z: Float, fx: Float, fy: Float) {
        val nz = z.coerceIn(1f, 5f)
        val r = nz / zoom
        val cx = fx - width / 2f
        val cy = fy - height / 2f
        tx = cx - (cx - tx) * r
        ty = cy - (cy - ty) * r
        zoom = nz
        apply()
    }

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(zoom * d.scaleFactor, d.focusX, d.focusY); return true }
    })
    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { onTap(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomTo(if (zoom > 1f) 1f else 2.5f, e.x, e.y); return true }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        taps.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; downX = e.rawX; downY = e.rawY; pulling = false }
            MotionEvent.ACTION_POINTER_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_POINTER_UP -> { val i = if (e.actionIndex == 0) 1 else 0; lastX = e.getX(i); lastY = e.getY(i) }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && !scaler.isInProgress) {
                if (zoom > 1f) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    tx += e.x - lastX
                    ty += e.y - lastY
                    apply()
                    lastX = e.x; lastY = e.y
                } else {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!pulling && abs(dy) > slop && abs(dy) > abs(dx) * 1.5f) { pulling = true; parent.requestDisallowInterceptTouchEvent(true) }
                    if (pulling) onDrag(dy)
                }
            }
            MotionEvent.ACTION_UP -> if (pulling) { pulling = false; onDrop(e.rawY - downY) }
            MotionEvent.ACTION_CANCEL -> if (pulling) { pulling = false; onDrop(0f) }
        }
        return true
    }
}
