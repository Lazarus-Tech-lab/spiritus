package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.saveAttachmentToDevice
import kotlin.math.abs

/**
 * Просмотр фото (перенос `MediaViewer`, #253): листание по фото чата, щипок и двойной тап — зум,
 * свайп вниз — закрыть (#165), «Сохранить». Сначала миниатюра, оригинал — по автозагрузке (#24)
 * или кнопке «Скачать». SECRET — расшифровка своим ключом.
 */
@SuppressLint("ViewConstructor")
class MediaViewer(
    context: Context,
    private val vm: MainViewModel,
    private val scope: CoroutineScope,
    images: List<AttachmentResponse>,
    initial: AttachmentResponse,
    private val secretKey: ByteArray?,
    private val auto: AutoDownloadConfig,
    private val onMessage: (String) -> Unit,
) : Overlay(context) {
    private val list = if (images.any { it.id == initial.id }) images else listOf(initial)
    private var index = list.indexOfFirst { it.id == initial.id }.coerceAtLeast(0)
    private lateinit var counter: TextView
    private lateinit var pager: RecyclerView
    private lateinit var root: FrameLayout
    private lateinit var topBar: View
    /** #365: тап по фото — спрятать счётчик, кнопки и системные полосы; второй тап — вернуть. */
    private val chrome by lazy { ViewerChrome(root) { listOf(topBar) } }

    override fun buildContent(): View {
        root = DismissFrame(context) { dismiss() }.apply { setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        pager = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = Pages()
            PagerSnapHelper().attachToRecyclerView(this)
            scrollToPosition(index)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state != RecyclerView.SCROLL_STATE_IDLE) return
                    val p = (rv.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition()
                    if (p >= 0) { index = p; counter.text = "${p + 1} / ${list.size}" }
                }
            })
        }
        root.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            insetsPadding(top = true)
        }
        top.addView(icon(R.drawable.ic_close, R.string.common_close) { dismiss() }, LinearLayout.LayoutParams(48.dp, 48.dp))
        counter = context.textView("${index + 1} / ${list.size}", Type.RowTitle).apply { setTextColor(0xFFFFFFFF.toInt()) }
        top.addView(counter, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(icon(R.drawable.ic_download, R.string.media_save) { save() }, LinearLayout.LayoutParams(48.dp, 48.dp))
        root.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        topBar = top
        return root
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private fun icon(res: Int, desc: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(res); scaleType = ImageView.ScaleType.CENTER
        imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        contentDescription = context.getString(desc)
        setOnClickListener { onClick() }
    }

    private fun save() {
        val att = list.getOrNull(index) ?: return
        scope.launch {
            val ok = runCatching { saveAttachmentToDevice(context, vm, att, secretKey) }.getOrDefault(false)
            onMessage(context.getString(if (ok) R.string.media_saved else R.string.media_save_failed))
        }
    }

    private val transform: ((ByteArray) -> ByteArray?)? = secretKey?.let { k -> { d: ByteArray -> SecretCrypto.decryptFile(k, d) } }

    private inner class Pages : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = list.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val box = FrameLayout(context).apply { layoutParams = RecyclerView.LayoutParams(parent.width.coerceAtLeast(1), MATCH) }
            box.addView(ZoomImageView(context).apply { onSingleTap = { chrome.toggle() } }, FrameLayout.LayoutParams(MATCH, MATCH))
            box.addView(ProgressBar(context).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt()) }, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            box.addView(context.textView(context.getString(R.string.action_download), Type.Strong).apply {
                setTextColor(0xFFFFFFFF.toInt()); setPadding(20.dp, 12.dp, 20.dp, 12.dp); background = roundRect(0x8C000000.toInt(), 22f.dp)
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            return object : RecyclerView.ViewHolder(box) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val box = h.itemView as FrameLayout
            (box.layoutParams as RecyclerView.LayoutParams).width = pager.width.coerceAtLeast(1)
            val iv = box.getChildAt(0) as ZoomImageView
            val spinner = box.getChildAt(1)
            val dl = box.getChildAt(2)
            val att = list[position]
            iv.reset()
            dl.visibility = View.GONE
            spinner.visibility = View.VISIBLE
            fun loadOriginal() {
                spinner.visibility = View.VISIBLE
                dl.visibility = View.GONE
                scope.launch {
                    val bmp = Images.load(context, "/api/attachments/${att.id}/content?variant=original", true, transform, maxSide = 2560)
                    spinner.visibility = View.GONE
                    if (bmp != null) iv.setImageBitmap(bmp) else onMessage(context.getString(R.string.media_save_failed))
                }
            }
            scope.launch {
                Images.load(context, "/api/attachments/${att.id}/content?variant=thumb", true, transform)?.let { iv.setImageBitmap(it) }
                if (auto.allows(MediaKind.PHOTO, att.sizeBytes, NetworkInfo.isWifi(context))) loadOriginal()
                else { spinner.visibility = View.GONE; dl.visibility = View.VISIBLE }
            }
            dl.setOnClickListener { loadOriginal() }
        }
    }

    /** Свайп вниз по незумленному фото закрывает просмотр (#165). */
    @SuppressLint("ViewConstructor")
    private inner class DismissFrame(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {
        override fun onDetachedFromWindow() { chrome.restore(); super.onDetachedFromWindow() } // #365
        private var y0 = 0f; private var x0 = 0f; private var dragging = false
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            val zoomed = (pager.findViewHolderForAdapterPosition(index)?.itemView as? FrameLayout)?.getChildAt(0)?.let { (it as ZoomImageView).zoomed } ?: false
            if (zoomed) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; x0 = e.rawX; dragging = false }
                MotionEvent.ACTION_MOVE -> if (abs(e.rawY - y0) > 24.dp && abs(e.rawY - y0) > abs(e.rawX - x0) * 1.5f) { dragging = true; return true }
            }
            return false
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(e)
            val dy = e.rawY - y0 // #345: закрывается свайпом и вниз, и вверх
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { pager.translationY = dy; alpha = 1f - (abs(dy) / height).coerceIn(0f, 0.6f) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    if (abs(dy) > 120.dp) onDismiss() else { pager.animate().translationY(0f).setDuration(150).start(); animate().alpha(1f).setDuration(150).start() }
                }
            }
            return true
        }
    }
}

/** Картинка с зумом 1–5×: щипок, двойной тап (2.5×), сдвиг в пределах картинки. */
class ZoomImageView(context: Context) : ImageView(context) {
    private val m = Matrix()
    private var scale = 1f
    private var base = 1f
    private var tx = 0f
    private var ty = 0f
    val zoomed: Boolean get() = scale > 1.01f
    /** #365: одиночный тап (не двойной) — спрятать/показать элементы просмотра. */
    var onSingleTap: (() -> Unit)? = null

    init { scaleType = ScaleType.MATRIX }

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(scale * d.scaleFactor, d.focusX, d.focusY); return true }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomTo(if (zoomed) 1f else 2.5f, e.x, e.y); return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { onSingleTap?.invoke(); return onSingleTap != null }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!zoomed) return false
            tx -= dx; ty -= dy; apply(); return true
        }
    })

    fun reset() { scale = 1f; tx = 0f; ty = 0f; setImageDrawable(null) }

    override fun setImageBitmap(bm: android.graphics.Bitmap?) {
        super.setImageBitmap(bm)
        post { fit() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); fit() }

    private fun fit() {
        val d = drawable ?: return
        if (width == 0 || d.intrinsicWidth <= 0) return
        base = minOf(width / d.intrinsicWidth.toFloat(), height / d.intrinsicHeight.toFloat())
        if (!zoomed) { tx = 0f; ty = 0f }
        apply()
    }

    private fun zoomTo(s: Float, fx: Float, fy: Float) {
        val ns = s.coerceIn(1f, 5f)
        val k = ns / scale
        tx = fx - (fx - (tx + width / 2f)) * k - width / 2f
        ty = fy - (fy - (ty + height / 2f)) * k - height / 2f
        scale = ns
        if (!zoomed) { tx = 0f; ty = 0f }
        apply()
    }

    private fun apply() {
        val d = drawable ?: return
        val s = base * scale
        val w = d.intrinsicWidth * s; val h = d.intrinsicHeight * s
        val maxX = ((w - width) / 2f).coerceAtLeast(0f); val maxY = ((h - height) / 2f).coerceAtLeast(0f)
        tx = tx.coerceIn(-maxX, maxX); ty = ty.coerceIn(-maxY, maxY)
        m.reset()
        m.postScale(s, s)
        m.postTranslate((width - w) / 2f + tx, (height - h) / 2f + ty)
        imageMatrix = m
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        gestures.onTouchEvent(e)
        if (zoomed || e.pointerCount > 1) parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

}

/** Открыть просмотр фото из экрана (настройки автозагрузки читаются в момент открытия). */
fun ru.spiritus.android.ui.AppScreen.showMediaViewer(images: List<AttachmentResponse>, initial: AttachmentResponse, secretKey: ByteArray?) {
    launch {
        val auto = vm.settings.autoDownload.first()
        app.overlays.show(MediaViewer(context, vm, scope, images, initial, secretKey, auto) { app.toast(it) })
    }
}

/**
 * #365: элементы просмотра по тапу — верхняя панель плавно прячется, строка состояния и навигация скрываются
 * (вытягиваются свайпом от края); при закрытии просмотра — [restore].
 */
class ViewerChrome(private val root: View, private val chrome: () -> List<View>) {
    var hidden = false
        private set

    private fun controller(): androidx.core.view.WindowInsetsControllerCompat? {
        val window = (root.context as? android.app.Activity)?.window ?: return null
        return androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
    }

    fun toggle() = set(!hidden)

    fun set(hide: Boolean) {
        hidden = hide
        for (v in chrome()) {
            v.animate().cancel()
            if (hide) v.animate().alpha(0f).setDuration(160).withEndAction { v.visibility = View.INVISIBLE }.start()
            else { v.visibility = View.VISIBLE; v.animate().alpha(1f).setDuration(160).start() }
        }
        controller()?.let { c ->
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hide) c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Вернуть системные полосы (закрытие просмотра). */
    fun restore() { if (hidden) controller()?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()); hidden = false }
}

