package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.VideoTrim
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.MediaCompress
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/**
 * Предпросмотр перед отправкой (#167): листание, исключение отдельных медиа, миниатюры, сжатие,
 * подпись, редактор фото, обрезка видео под роликом, «Отправить как файлы» в меню.
 */
@SuppressLint("ViewConstructor")
class AttachPreview(
    private val screen: AppScreen, uris: List<Uri>, private val caption: String,
    /** (медиа, подпись, сжимать, как файлы). */
    private val onSend: (List<Uri>, String, Boolean, Boolean) -> Unit,
) : Overlay(screen.context) {
    private val uris = uris.toMutableList()
    private val removed = HashSet<Uri>()
    private val durations = HashMap<Uri, Long>()
    private val trims = HashMap<Uri, Pair<Long, Long>>()
    private var index = 0
    private var compress = true
    private var busy = false

    private lateinit var counter: TextView
    private lateinit var edit: View
    private lateinit var include: ImageView
    private lateinit var pages: RecyclerView
    private lateinit var trimBar: VideoTrimBar
    private lateinit var thumbs: LinearLayout
    private lateinit var field: EditText
    private lateinit var send: ImageView
    private lateinit var compressBox: LinearLayout

    override val cancelable: Boolean get() = !busy
    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)
    private fun mime(u: Uri) = context.contentResolver.getType(u).orEmpty()

    override fun buildContent(): View = context.vbox {
        setBackgroundColor(Color.BLACK)
        insetsPadding(top = true, bottom = true)
        hbox(MATCH, 56.dp) {
            iconButton(R.drawable.ic_close, context.getString(R.string.common_cancel), { Color.WHITE }) { if (!busy) dismiss() }
            counter = text("", Type.Toolbar, 0) { weight = 1f; color { Color.WHITE } }
            edit = iconButton(R.drawable.ic_edit, context.getString(R.string.photo_edit), { Color.WHITE }) {
                val i = index
                screen.app.overlays.show(PhotoEditor(screen, uris[i]) { edited -> uris[i] = edited; pages.adapter?.notifyItemChanged(i); buildThumbs(); select(i) })
            }
            iconButton(R.drawable.ic_more, context.getString(R.string.chat_menu), { Color.WHITE }) {
                screen.app.overlays.show(Sheet(context, null, listOf(MenuItem(context.getString(R.string.attach_send_as_files), R.drawable.ic_file) { submit(asFiles = true) })))
            }
        }
        val frame = FrameLayout(context)
        val lm = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
        pages = RecyclerView(context).apply {
            layoutManager = lm
            itemAnimator = null
            adapter = Pages()
            PagerSnapHelper().attachToRecyclerView(this)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val i = lm.findFirstCompletelyVisibleItemPosition()
                    if (i >= 0 && i != index) select(i)
                }
            })
        }
        frame.addView(pages, FrameLayout.LayoutParams(MATCH, MATCH))
        include = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            pad(6.dp)
            setImageResource(R.drawable.ic_check)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            contentDescription = context.getString(R.string.redesign_select)
            setOnClickListener {
                val u = uris[index]
                if (u in removed) removed -= u else if (uris.size - removed.size > 1) removed += u
                render()
            }
        }
        frame.addView(include, FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.TOP or Gravity.END).apply { setMargins(12.dp, 12.dp, 12.dp, 12.dp) })
        add(frame, MATCH, 0) { weight = 1f }
        trimBar = add(VideoTrimBar(screen), MATCH, WRAP) { pad(16.dp, 8.dp, 16.dp, 0) }
        trimBar.onRange = { a, b -> trims[uris[index]] = a to b }
        thumbs = LinearLayout(context)
        add(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(thumbs); visible = uris.size > 1 }, MATCH, WRAP) { pad(12.dp, 8.dp, 12.dp, 0) }
        compressBox = hbox(MATCH, 48.dp) {
            pad(12.dp, 0)
            val box = add(android.widget.CheckBox(context).apply {
                isChecked = compress
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                setTextColor(Color.WHITE)
                text = context.getString(R.string.attach_compress)
                setOnCheckedChangeListener { _, on -> compress = on }
            }, WRAP, WRAP)
            box.textSize = 15f
        }
        compressBox.visible = uris.any { MediaCompress.isCompressible(mime(it)) }
        hbox(MATCH, WRAP) {
            pad(12.dp, 8.dp)
            gravity = Gravity.BOTTOM
            field = add(ru.spiritus.android.ui.kit.textField(context, context.getString(R.string.chat_message_hint)), 0, WRAP) {
                weight = 1f
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                maxLines = 4
                pad(20.dp, 12.dp)
                setText(caption)
                setSelection(text.length)
            }
            send = add(ImageView(context).apply {
                setImageResource(R.drawable.ic_send)
                scaleType = ImageView.ScaleType.CENTER
                background = oval(Theme.palette.brand)
                imageTintList = android.content.res.ColorStateList.valueOf(Theme.palette.onBrand)
                contentDescription = context.getString(R.string.common_send)
                setOnClickListener { submit(asFiles = false) }
            }, 48.dp, 48.dp) { margins(start = 8.dp) }
        }
        buildThumbs()
        select(0)
    }

    private fun buildThumbs() {
        thumbs.removeAllViews()
        uris.forEachIndexed { i, u ->
            thumbs.add(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipRound(10f.dp)
                setBackgroundColor(Color.DKGRAY)
                setOnClickListener { pages.scrollToPosition(i); select(i) }
                screen.launch { withContext(Dispatchers.IO) { loadThumbnail(context, u) }?.let { setImageBitmap(it) } }
            }, 56.dp, 56.dp) { margins(end = 8.dp) }
        }
        render()
    }

    private fun select(i: Int) {
        index = i
        render()
        val u = uris[i]
        trimBar.visible = false
        if (mime(u).startsWith("video/")) screen.launch {
            val d = durations[u] ?: withContext(Dispatchers.IO) { VideoTrim.durationMs(context, u) }.also { durations[u] = it }
            if (index == i && d > 0) { trimBar.visible = true; trimBar.bind(u, d, trims[u] ?: (0L to d)) }
        }
    }

    private fun render() {
        val u = uris[index]
        counter.text = "${index + 1} / ${uris.size}"
        edit.visible = mime(u).let { it.startsWith("image/") && it != "image/gif" }
        include.visible = uris.size > 1
        include.background = if (u in removed) roundRect(0x66000000, 18f.dp, Color.WHITE, 2.dp) else oval(Theme.palette.accent)
        include.imageAlpha = if (u in removed) 0 else 255
        for (i in 0 until thumbs.childCount) thumbs.getChildAt(i).apply {
            alpha = if (uris[i] in removed) 0.35f else 1f
            foreground = if (i == index) roundRect(Color.TRANSPARENT, 10f.dp, Color.WHITE, 2.dp) else null
        }
    }

    private fun submit(asFiles: Boolean) {
        if (busy) return
        val selected = uris.filter { it !in removed }
        busy = true
        send.alpha = 0.5f
        screen.launch {
            // Обрезка (#167) — при отправке, без перекодирования.
            val ready = selected.map { u ->
                val r = trims[u]
                val d = durations[u]
                if (r == null || d == null || VideoTrim.isFullRange(r.first, r.second, d)) return@map u
                val out = File(context.cacheDir, "shared/${System.nanoTime()}/trimmed.mp4").apply { parentFile?.mkdirs() }
                val ok = withContext(Dispatchers.IO) { VideoTrim.trim(context, u, r.first, r.second, out) }
                if (ok) FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out) else null
            }
            busy = false
            send.alpha = 1f
            if (ready.any { it == null }) { screen.app.toast(context.getString(R.string.video_trim_failed)); return@launch }
            val text = field.text.toString().trim()
            dismiss()
            onSend(ready.filterNotNull(), text, compress, asFiles)
        }
    }

    private inner class Page(val frame: FrameLayout) : RecyclerView.ViewHolder(frame) { var job: Job? = null }

    private inner class Pages : RecyclerView.Adapter<Page>() {
        override fun getItemCount() = uris.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Page(FrameLayout(context).apply { layoutParams = RecyclerView.LayoutParams(MATCH, MATCH) })
        override fun onBindViewHolder(h: Page, position: Int) {
            h.job?.cancel()
            h.frame.removeAllViews()
            val u = uris[position]
            if (mime(u).startsWith("video/")) h.frame.addView(LocalVideo(context, u) { trims[u] }, FrameLayout.LayoutParams(MATCH, MATCH))
            else {
                val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                h.frame.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
                h.job = screen.launch { withContext(Dispatchers.IO) { decodeSampled({ context.contentResolver.openInputStream(u) }, 2048) }?.let { iv.setImageBitmap(it) } }
            }
        }
        override fun onViewRecycled(h: Page) { h.job?.cancel(); h.frame.removeAllViews() }
    }
}

/** Ролик в предпросмотре: тап — играть/пауза, воспроизведение в пределах выбранного отрезка. */
@SuppressLint("ViewConstructor")
private class LocalVideo(context: Context, private val uri: Uri, private val range: () -> Pair<Long, Long>?) : FrameLayout(context) {
    private val video = android.widget.VideoView(context)
    private val play = ImageView(context).apply {
        setImageResource(R.drawable.ic_play)
        scaleType = ImageView.ScaleType.CENTER
        background = oval(0x8C000000.toInt())
        imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
    }
    private val watch = object : Runnable {
        override fun run() {
            if (!video.isPlaying) { play.visible = true; return }
            val end = range()?.second
            if (end != null && video.currentPosition >= end) { video.pause(); play.visible = true } else postDelayed(this, 100)
        }
    }

    init {
        addView(video, LayoutParams(WRAP, WRAP, Gravity.CENTER))
        addView(play, LayoutParams(56.dp, 56.dp, Gravity.CENTER))
        video.setVideoURI(uri)
        // Первый кадр вместо чёрного экрана.
        video.setOnPreparedListener { video.seekTo(1) }
        video.setOnErrorListener { _, _, _ -> play.visible = false; true }
        setOnClickListener {
            if (video.isPlaying) { video.pause(); play.visible = true }
            else {
                val (a, b) = range() ?: (0L to Long.MAX_VALUE)
                if (video.currentPosition < a || video.currentPosition >= b) video.seekTo(a.toInt())
                video.start()
                play.visible = false
                post(watch)
            }
        }
    }

    override fun onDetachedFromWindow() { removeCallbacks(watch); video.stopPlayback(); super.onDetachedFromWindow() }
}

/** Полоса обрезки видео: кадры ролика и две ручки; подпись «0:03 – 0:12 (0:09)». */
@SuppressLint("ViewConstructor")
class VideoTrimBar(private val screen: AppScreen) : LinearLayout(screen.context) {
    var onRange: (Long, Long) -> Unit = { _, _ -> }
    private var uri: Uri? = null
    private var duration = 1L
    private var from = 0L
    private var to = 1L
    private var frames: List<Bitmap?> = emptyList()
    private var job: Job? = null
    private val strip = Strip()
    private val label: TextView

    init {
        orientation = VERTICAL
        add(strip, MATCH, 48.dp)
        label = text("", Type.Caption) { color { Color.WHITE }; margins(top = 6.dp) }
    }

    fun bind(u: Uri, durationMs: Long, range: Pair<Long, Long>) {
        duration = durationMs.coerceAtLeast(1)
        from = range.first
        to = range.second
        if (uri != u) {
            uri = u
            frames = emptyList()
            job?.cancel()
            job = screen.launch {
                frames = withContext(Dispatchers.IO) {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(context, u)
                        List(COUNT) { i ->
                            val at = duration * 1000 * i / COUNT
                            if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160) else r.getFrameAtTime(at)
                        }
                    } catch (e: RuntimeException) {
                        emptyList()
                    } finally {
                        runCatching { r.release() }
                    }
                }
                strip.invalidate()
            }
        }
        render()
    }

    private fun clock(ms: Long) = formatDurationRecording((ms / 1000).toInt())
    private fun render() { label.text = context.getString(R.string.video_trim_range, clock(from), clock(to), clock(to - from)); strip.invalidate() }

    @SuppressLint("ClickableViewAccessibility")
    private inner class Strip : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private var grab = 0
        private val pad = 12f.dp
        private fun xOf(ms: Long) = pad + (width - 2 * pad) * ms / duration

        override fun onDraw(c: Canvas) {
            val w = (width - 2 * pad) / COUNT
            frames.forEachIndexed { i, b ->
                if (b == null) return@forEachIndexed
                val side = minOf(b.width.toFloat(), b.height * w / height).toInt().coerceAtLeast(1)
                val x = (b.width - side) / 2
                c.drawBitmap(b, Rect(x, 0, x + side, b.height), RectF(pad + i * w, 0f, pad + (i + 1) * w, height.toFloat()), paint)
            }
            paint.color = 0x99000000.toInt()
            c.drawRect(pad, 0f, xOf(from), height.toFloat(), paint)
            c.drawRect(xOf(to), 0f, width - pad, height.toFloat(), paint)
            paint.color = Color.WHITE
            c.drawRect(xOf(from), 0f, xOf(to), 2f.dp, paint)
            c.drawRect(xOf(from), height - 2f.dp, xOf(to), height.toFloat(), paint)
            c.drawRoundRect(xOf(from) - 10f.dp, 0f, xOf(from), height.toFloat(), 4f.dp, 4f.dp, paint)
            c.drawRoundRect(xOf(to), 0f, xOf(to) + 10f.dp, height.toFloat(), 4f.dp, 4f.dp, paint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val ms = ((e.x - pad) / (width - 2 * pad) * duration).toLong().coerceIn(0, duration)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { grab = if (abs(e.x - xOf(from)) <= abs(e.x - xOf(to))) 1 else 2; parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> {
                    val min = minOf(1000L, duration)
                    if (grab == 1) from = ms.coerceAtMost(to - min).coerceAtLeast(0) else to = ms.coerceAtLeast(from + min).coerceAtMost(duration)
                    render()
                    onRange(from, to)
                }
            }
            return true
        }
    }

    private companion object { const val COUNT = 8 }
}
