package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.VideoTrim
import ru.spiritus.android.ui.MediaCompress
import ru.spiritus.android.ui.decodeSampled
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.PopupMenu
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.loadThumbnail
import ru.spiritus.android.ui.readUriParts
import java.io.File

/** Результат окна отправки: выбранные (уже обрезанные) Uri, подпись, сжатие, «как файлы». */
class AttachSendRequest(val uris: List<Uri>, val caption: String, val compress: Boolean, val asFiles: Boolean)

/**
 * Окно перед отправкой вложений (перенос `AttachPreviewDialog`, #167/#253): листание медиа,
 * исключение отдельных (кружок в углу), миниатюры, обрезка видео (режется при отправке),
 * «Сжимать фото и видео», подпись (переносится из поля ввода, #74), ⋮ → «Отправить как файлы»,
 * редактор фото. Окно закрывается сразу по «Отправить» — прогресс виден в ленте (#84).
 */
@SuppressLint("ViewConstructor")
class AttachPreview(
    context: Context,
    private val scope: CoroutineScope,
    initial: List<Uri>,
    private val initialCaption: String,
    private val onEditPhoto: (Uri, EditMode, (Uri) -> Unit) -> Unit,
    private val onSend: (AttachSendRequest) -> Unit,
) : Overlay(context) {
    override val cancelable: Boolean get() = true
    private val uris = initial.toMutableList()
    private val removed = HashSet<Uri>()
    private val durations = HashMap<Uri, Long>()
    private val trims = HashMap<Uri, Pair<Long, Long>>()
    private var index = 0
    private var compress = true
    private var trimming = false

    private lateinit var counter: TextView
    private lateinit var pager: RecyclerView
    private lateinit var include: TextView
    private lateinit var thumbs: LinearLayout
    private lateinit var trimBar: RangeBar
    private lateinit var trimLabel: TextView
    private lateinit var caption: EditText
    private lateinit var editTools: LinearLayout
    private lateinit var compressBtn: TextView
    private lateinit var sendBtn: FrameLayout

    override fun buildContent(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF000000.toInt())
            setPadding(8.dp, 8.dp, 8.dp, 8.dp)
            insetsPadding(top = true, bottom = true, ime = true)
            isClickable = true
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(whiteIcon(R.drawable.ic_close, R.string.common_cancel) { dismiss() }, LinearLayout.LayoutParams(48.dp, 48.dp))
        counter = context.textView(null, Type.RowTitle).apply { setTextColor(0xFFFFFFFF.toInt()) }
        top.addView(counter, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(whiteIcon(R.drawable.ic_more, R.string.redesign_more) { v -> showMore(v) }, LinearLayout.LayoutParams(48.dp, 48.dp))
        root.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        val pagerBox = FrameLayout(context)
        pager = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = PageAdapter()
            PagerSnapHelper().attachToRecyclerView(this)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_IDLE) {
                        val pos = (rv.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition()
                        if (pos >= 0 && pos != index) { index = pos; render() }
                    }
                }
            })
        }
        pagerBox.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))
        include = context.textView(null, Type.Badge).apply { gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()) }
        include.setOnClickListener { toggleInclude() }
        pagerBox.addView(include, FrameLayout.LayoutParams(32.dp, 32.dp, Gravity.TOP or Gravity.END).apply { setMargins(8.dp, 8.dp, 8.dp, 8.dp) })
        root.addView(pagerBox, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // Инструменты редактора сразу под картинкой (#589): тап открывает редактор в нужном режиме.
        editTools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(
            Triple(R.drawable.ic_crop, R.string.photo_edit_crop, EditMode.CROP),
            Triple(R.drawable.ic_brush, R.string.photo_edit_draw, EditMode.DRAW),
            Triple(R.drawable.ic_text, R.string.photo_edit_text, EditMode.TEXT),
        ).forEach { (icon, desc, mode) ->
            editTools.addView(whiteIcon(icon, desc) { editCurrent(mode) }, LinearLayout.LayoutParams(56.dp, 48.dp))
        }
        root.addView(editTools, LinearLayout.LayoutParams(MATCH, WRAP))

        trimBar = RangeBar(context) { s, e -> trims[uris[index]] = s to e; renderTrim() }
        root.addView(trimBar, LinearLayout.LayoutParams(MATCH, 44.dp).apply { topMargin = 8.dp })
        trimLabel = context.textView(null, Type.Caption).apply { setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER }
        root.addView(trimLabel, LinearLayout.LayoutParams(MATCH, WRAP))

        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        thumbs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(thumbs)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 8.dp })

        val bottom = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        caption = ru.spiritus.android.ui.kit.textField(context, context.getString(R.string.chat_message_hint)).apply {
            setText(initialCaption)
            maxLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = roundRect(0xFF1E2029.toInt(), 24f.dp)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0x99FFFFFF.toInt())
        }
        bottom.addView(caption, LinearLayout.LayoutParams(0, WRAP, 1f))
        // Переключатель сжатия — слева от «Отправить» (#589).
        if (uris.any { MediaCompress.isCompressible(context.contentResolver.getType(it)) }) {
            compressBtn = context.textView(null, Type.Caption).apply {
                gravity = Gravity.CENTER
                setPadding(12.dp, 0, 12.dp, 0)
                setOnClickListener { compress = !compress; renderCompress() }
            }
            renderCompress()
            bottom.addView(compressBtn, LinearLayout.LayoutParams(WRAP, 52.dp).apply { marginStart = 8.dp })
        }
        sendBtn = FrameLayout(context).apply {
            background = oval(Theme.palette.brand)
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_send); scaleType = ImageView.ScaleType.CENTER
                imageTintList = android.content.res.ColorStateList.valueOf(Theme.palette.onBrand)
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            contentDescription = context.getString(R.string.common_send)
            setOnClickListener { send(asFiles = false) }
        }
        bottom.addView(sendBtn, LinearLayout.LayoutParams(52.dp, 52.dp).apply { marginStart = 8.dp })
        root.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 8.dp })
        render()
        return root
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private fun whiteIcon(icon: Int, desc: Int, onClick: (View) -> Unit) = ImageView(context).apply {
        setImageResource(icon); scaleType = ImageView.ScaleType.CENTER
        imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        contentDescription = context.getString(desc)
        setOnClickListener(onClick)
    }

    private fun mime(u: Uri) = context.contentResolver.getType(u) ?: ""

    private fun render() {
        val u = uris.getOrNull(index) ?: return
        counter.text = "${index + 1} / ${uris.size}"
        val included = u !in removed
        include.visibility = if (uris.size > 1) View.VISIBLE else View.GONE
        include.background = if (included) oval(Theme.palette.accent) else roundRect(0x80000000.toInt(), 16f.dp, 0xFFFFFFFF.toInt(), 2.dp)
        include.text = if (included) "✓" else ""
        editTools.visibility = if (mime(u).startsWith("image/") && mime(u) != "image/gif") View.VISIBLE else View.GONE
        val isVideo = mime(u).startsWith("video/")
        if (isVideo && u !in durations) scope.launch {
            durations[u] = withContext(Dispatchers.IO) { VideoTrim.durationMs(context, u) }
            render()
        }
        val d = durations[u]
        trimBar.visibility = if (isVideo && d != null && d > 0) View.VISIBLE else View.GONE
        trimLabel.visibility = trimBar.visibility
        if (d != null) {
            val r = trims[u] ?: (0L to d)
            trimBar.durationMs = d
            trimBar.set(r.first.toFloat() / d, r.second.toFloat() / d, Theme.palette.accent)
            renderTrim()
        }
        renderThumbs()
    }

    private fun renderTrim() {
        val u = uris.getOrNull(index) ?: return
        val d = durations[u] ?: return
        val (s, e) = trims[u] ?: (0L to d)
        trimLabel.text = context.getString(R.string.video_trim_range, formatDuration((s / 1000).toInt()).ifEmpty { "0:00" },
            formatDuration((e / 1000).toInt()).ifEmpty { "0:00" }, formatDuration(((e - s) / 1000).toInt()).ifEmpty { "0:00" })
        trimBar.setFractions(s.toFloat() / d, e.toFloat() / d)
    }

    private fun renderThumbs() {
        thumbs.removeAllViews()
        if (uris.size <= 1) return
        uris.forEachIndexed { i, u ->
            val iv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                alpha = if (u in removed) 0.35f else 1f
                background = if (i == index) roundRect(0, 10f.dp, Theme.palette.accent, 2.dp) else roundRect(0xFF333333.toInt(), 10f.dp)
                setPadding(2.dp, 2.dp, 2.dp, 2.dp)
                clipToOutline = true
                setOnClickListener { index = i; pager.smoothScrollToPosition(i); render() }
            }
            thumbs.addView(iv, LinearLayout.LayoutParams(56.dp, 56.dp).apply { marginEnd = 8.dp })
            scope.launch { iv.setImageBitmap(withContext(Dispatchers.IO) { runCatching { loadThumbnail(context, u) }.getOrNull() }) }
        }
    }

    private fun toggleInclude() {
        val u = uris[index]
        if (u in removed) removed -= u
        else if (uris.size - removed.size > 1) removed += u
        render()
    }

    private fun renderCompress() {
        compressBtn.text = context.getString(if (compress) R.string.attach_compress_on else R.string.attach_compress_off)
        compressBtn.setTextColor(0xFFFFFFFF.toInt())
        compressBtn.setCompoundDrawablesWithIntrinsicBounds(
            if (compress) R.drawable.ic_check else R.drawable.ic_image, 0, 0, 0)
        compressBtn.compoundDrawablePadding = 6.dp
        compressBtn.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (compress) Theme.palette.accent else 0xFFFFFFFF.toInt())
        compressBtn.background = roundRect(0xFF1E2029.toInt(), 26f.dp)
        compressBtn.contentDescription = context.getString(R.string.attach_compress)
    }

    private fun editCurrent(mode: EditMode) {
        val i = index
        onEditPhoto(uris[i], mode) { edited -> uris[i] = edited; pager.adapter?.notifyItemChanged(i); render() }
    }

    private fun showMore(anchor: View) {
        val loc = IntArray(2).also { anchor.getLocationInWindow(it) }
        host.show(PopupMenu(context, loc[0] - 220.dp, loc[1] + anchor.height, listOf(
            MenuItem(context.getString(R.string.attach_send_as_files), R.drawable.ic_file) { send(asFiles = true) },
        )))
    }

    /** Применить обрезки к выбранным видео (#167) и отправить. */
    private fun send(asFiles: Boolean) {
        if (trimming) return
        val selected = uris.filter { it !in removed }
        val pending = selected.filter { u -> val r = trims[u]; val d = durations[u]; r != null && d != null && !VideoTrim.isFullRange(r.first, r.second, d) }
        val text = caption.text.toString().trim()
        if (pending.isEmpty()) { dismiss(); onSend(AttachSendRequest(selected, text, compress, asFiles)); return }
        trimming = true
        sendBtn.alpha = 0.5f
        scope.launch {
            val mapped = selected.map { u ->
                if (u !in pending) return@map u
                val (s, e) = trims.getValue(u)
                val out = File(context.cacheDir, "shared/${System.nanoTime()}/trimmed.mp4")
                val ok = withContext(Dispatchers.IO) { VideoTrim.trim(context, u, s, e, out) }
                if (ok) FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out) else null
            }
            trimming = false
            sendBtn.alpha = 1f
            if (mapped.any { it == null }) Toast.makeText(context, context.getString(R.string.video_trim_failed), Toast.LENGTH_SHORT).show()
            else { dismiss(); onSend(AttachSendRequest(mapped.filterNotNull(), text, compress, asFiles)) }
        }
    }

    // ---------- Страницы ----------

    private class Page(val box: FrameLayout) : RecyclerView.ViewHolder(box) { var job: Job? = null; var video: VideoView? = null }

    private inner class PageAdapter : RecyclerView.Adapter<Page>() {
        override fun getItemCount() = uris.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Page(FrameLayout(context).apply {
            layoutParams = RecyclerView.LayoutParams(parent.width.coerceAtLeast(1), MATCH)
        })

        override fun onBindViewHolder(h: Page, position: Int) {
            h.job?.cancel(); h.video?.stopPlayback(); h.box.removeAllViews(); h.video = null
            (h.box.layoutParams as RecyclerView.LayoutParams).width = pager.width.coerceAtLeast(1)
            val u = uris[position]
            val m = mime(u)
            when {
                m.startsWith("video") -> {
                    val v = VideoView(context)
                    h.video = v
                    h.box.addView(v, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
                    v.setVideoURI(u)
                    v.setOnPreparedListener { it.isLooping = false; v.start() }
                    v.setOnCompletionListener { v.seekTo(0); v.start() }
                    // Превью крутит выбранный для обрезки отрезок.
                    h.job = scope.launch {
                        while (true) {
                            delay(150)
                            val r = trims[u] ?: continue
                            if (v.currentPosition >= r.second || v.currentPosition < r.first - 500) v.seekTo(r.first.toInt())
                        }
                    }
                }
                m.startsWith("image") -> {
                    val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    h.box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
                    h.job = scope.launch {
                        iv.setImageBitmap(withContext(Dispatchers.IO) { decodeSampled({ context.contentResolver.openInputStream(u) }, 1600) })
                    }
                }
                else -> {
                    val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
                    col.addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_file); imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
                    }, LinearLayout.LayoutParams(72.dp, 72.dp))
                    col.addView(context.textView(runCatching { readUriParts(context, u).second }.getOrDefault(u.lastPathSegment ?: ""), Type.Body).apply { setTextColor(0xFFFFFFFF.toInt()) })
                    h.box.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
                }
            }
        }

        override fun onViewRecycled(h: Page) { h.job?.cancel(); h.video?.stopPlayback() }
    }
}

/** Двухручечный выбор диапазона (обрезка видео): затемнение вне диапазона. */
@SuppressLint("ViewConstructor")
class RangeBar(context: Context, private val onChange: (Long, Long) -> Unit) : FrameLayout(context) {
    private val trim = TrimWaveformView(context)
    private var duration = 1L

    init {
        addView(trim, LayoutParams(MATCH, MATCH))
        background = roundRect(0xFF1E2029.toInt(), 10f.dp)
    }

    fun set(start: Float, end: Float, color: Int) {
        trim.color = color
        trim.levels = List(40) { 0.55f }
        trim.start = start; trim.end = end
        trim.onChange = { s, e -> onChange((s * duration).toLong(), (e * duration).toLong()) }
    }

    fun setFractions(s: Float, e: Float) { trim.start = s; trim.end = e }

    /** Длительность видео для пересчёта долей в миллисекунды. */
    var durationMs: Long
        get() = duration
        set(v) { duration = v.coerceAtLeast(1) }
}
