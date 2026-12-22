package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.InputFilter
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.STICKER_TEXT_COLORS
import ru.spiritus.android.ui.StickerContent
import ru.spiritus.android.ui.StickerEditorTool
import ru.spiritus.android.ui.StickerStroke
import ru.spiritus.android.ui.StickerText
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.decodeStickerSource
import ru.spiritus.android.ui.drawStickerContent
import ru.spiritus.android.ui.encodeStickerWebp
import ru.spiritus.android.ui.exportSticker
import ru.spiritus.android.ui.exportStickerGif
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.renderGifFrame
import ru.spiritus.android.ui.scanGifTimeline
import ru.spiritus.android.ui.stickerClampPan
import ru.spiritus.android.ui.stickerCoverSize
import ru.spiritus.android.ui.stickerHitText
import ru.spiritus.android.ui.stickerZoom
import ru.spiritus.android.ui.widgets.ChipRow
import ru.spiritus.android.ui.widgets.errorLine
import ru.spiritus.android.ui.widgets.page
import ru.spiritus.android.ui.widgets.setOrHide
import ru.spiritus.android.ui.widgets.startForResult

/**
 * Холст редактора стикера: обрезка (панорама и масштаб), штрихи, ластик и подписи.
 * Координаты нормированы к стороне кадра, поэтому экспорт 512×512 совпадает с превью.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class StickerCanvas(context: Context) : View(context) {
    var source: Bitmap? = null
        set(v) { field = v; zoom = 1f; panX = 0f; panY = 0f; content = StickerContent(); history = emptyList(); selected = null; invalidate() }
    var tool = StickerEditorTool.MOVE
        set(v) { field = v; selected = null }
    var brush = 0.035f
    var color = STICKER_TEXT_COLORS.first()
    var zoom = 1f; private set
    var panX = 0f; private set
    var panY = 0f; private set
    var content = StickerContent(); private set
    var history: List<StickerContent> = emptyList(); private set
    var selected: Int? = null
        set(v) { field = v; onChanged() }
    /** Выбор подписи, новая запись истории — обновить панель инструментов. */
    var onChanged: () -> Unit = {}

    /** Штрих под пальцем: рисуется сразу, фиксируется при отпускании. */
    private var live: MutableList<Float>? = null
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { transform(d.scaleFactor, 0f, 0f); return true }
    })

    init {
        // Ластик (DST_OUT) должен вырезать только холст, а не фон превью.
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun commit(next: StickerContent) {
        history = (history + content).takeLast(40)
        content = next
        invalidate()
        onChanged()
    }

    fun undo() {
        content = history.lastOrNull() ?: return
        history = history.dropLast(1)
        selected = null
        invalidate()
    }

    private fun transform(factor: Float, dx: Float, dy: Float) {
        val src = source ?: return
        zoom = stickerZoom(zoom * factor)
        val (w, h) = stickerCoverSize(src.width.toFloat(), src.height.toFloat(), zoom)
        val (x, y) = stickerClampPan(panX + dx / width, panY + dy / height, w, h)
        panX = x
        panY = y
        invalidate()
    }

    private fun stroke(points: List<Float>): StickerStroke {
        val erase = tool == StickerEditorTool.ERASE
        return StickerStroke(points, brush, erase, if (erase) 0xFFFFFFFF.toInt() else color)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (source == null) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        when (tool) {
            StickerEditorTool.MOVE -> move(e)
            StickerEditorTool.ERASE, StickerEditorTool.DRAW -> draw(e)
            StickerEditorTool.TEXT -> text(e)
        }
        return true
    }

    private fun move(e: MotionEvent) {
        scale.onTouchEvent(e)
        // Центр касаний: при добавлении и снятии пальца точка отсчёта берётся заново, без рывка.
        val up = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) e.actionIndex else -1
        var x = 0f
        var y = 0f
        var n = 0
        for (i in 0 until e.pointerCount) if (i != up) { x += e.getX(i); y += e.getY(i); n++ }
        x /= n
        y /= n
        if (e.actionMasked == MotionEvent.ACTION_MOVE) transform(1f, x - lastX, y - lastY)
        lastX = x
        lastY = y
    }

    private fun draw(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> live = mutableListOf(e.x / width, e.y / height)
            MotionEvent.ACTION_MOVE -> live?.let { it += e.x / width; it += e.y / height }
            MotionEvent.ACTION_UP -> { val p = live; live = null; if (p != null) commit(content.copy(strokes = content.strokes + stroke(p.toList()))) }
            MotionEvent.ACTION_CANCEL -> live = null
        }
        invalidate()
    }

    private fun text(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                dragging = false
                selected = stickerHitText(content.texts, e.x / width, e.y / height)
            }
            MotionEvent.ACTION_MOVE -> {
                val i = selected ?: return
                if (!dragging && hypot(e.x - downX, e.y - downY) < slop) return
                if (!dragging) { dragging = true; history = (history + content).takeLast(40); onChanged() }
                content = content.copy(texts = content.texts.mapIndexed { n, t -> if (n == i) t.copy(x = (e.x / width).coerceIn(0f, 1f), y = (e.y / height).coerceIn(0f, 1f)) else t })
                invalidate()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val src = source ?: return
        val shown = live?.let { content.copy(strokes = content.strokes + stroke(it)) } ?: content
        drawStickerContent(canvas, width.toFloat(), src, zoom, panX, panY, shown)
    }
}

/** Редактор стикера (#13): картинка или GIF — обрезка, ластик, рисунок, подпись; WebM уходит как есть. */
class StickerEditorScreen(override val dest: Dest.StickerEditor) : AppScreen() {
    private lateinit var canvas: StickerCanvas
    private lateinit var pick: TextView
    private lateinit var empty: TextView
    private lateinit var spinner: View
    private lateinit var webmHint: TextView
    private lateinit var error: TextView
    private lateinit var tools: FrameLayout
    private lateinit var brushBox: LinearLayout
    private lateinit var textBox: LinearLayout
    private lateinit var colors: LinearLayout
    private lateinit var sizeBar: SeekBar
    private lateinit var selectedBox: LinearLayout
    private lateinit var hint: TextView
    private lateinit var undo: View
    private lateinit var emoji: EditText
    private lateinit var save: TextView

    private var gif: ByteArray? = null
    private var gifTimes: List<Int> = emptyList()
    private var webm: ByteArray? = null
    private var textSize = 0.12f
    private var decoding = false
    private var busy = false

    override fun build(): View = page(string(R.string.sticker_editor_title), ime = true) {
        val scroll = add(ScrollView(context), MATCH, 0) { weight = 1f; clipToPadding = false; insetsPadding(bottom = true) }
        val col = context.vbox { pad(20.dp, 8.dp, 20.dp, 16.dp) }
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        with(col) {
            pick = button(string(R.string.sticker_editor_pick), filled = false) { if (!busy && !decoding) context.startForResult(ActivityResultContracts.GetContent(), "image/*") { it?.let(::loadImage) } }
            button(string(R.string.sticker_editor_pick_webm), filled = false) { if (!busy && !decoding) context.startForResult(ActivityResultContracts.GetContent(), "video/webm") { it?.let(::loadWebm) } }.margins(top = 8.dp)
            webmHint = text(string(R.string.sticker_editor_webm_hint), Type.Subtitle, MATCH) { color { it.muted }; margins(top = 6.dp); visible = false }
            val square = SquareFrame(context)
            square.themed { p -> background = roundRect(p.surf, 16f.dp) }
            square.clipRound(16f.dp)
            canvas = StickerCanvas(context)
            square.addView(canvas, FrameLayout.LayoutParams(MATCH, MATCH))
            empty = TextView(context).apply { text = string(R.string.sticker_editor_empty); gravity = Gravity.CENTER; pad(24.dp); color { it.muted } }
            square.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
            spinner = context.progress().apply { visible = false }
            square.addView(spinner, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            // На планшете квадрат во всю ширину не помещается по высоте.
            add(square, if (app.isTablet) 420.dp else MATCH, WRAP) { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(top = 12.dp) }
            error = errorLine()
            tools = add(FrameLayout(context), MATCH, WRAP) { margins(top = 12.dp) }
            brushBox = vbox(MATCH, WRAP) {
                text(string(R.string.sticker_editor_brush_size), Type.Subtitle) { margins(top = 10.dp) }
                slider(0.01f, 0.12f, canvas.brush, { canvas.brush = it })
            }
            textBox = vbox(MATCH, WRAP) { button(string(R.string.sticker_editor_text_add), filled = false) { editText(null) }.margins(top = 10.dp) }
            colors = hbox(MATCH, 44.dp) { margins(top = 8.dp) }
            for (c in STICKER_TEXT_COLORS) colors.add(View(context), 30.dp, 30.dp) {
                margins(end = 10.dp)
                tag = c
                setOnClickListener { pickColor(c) }
            }
            with(textBox) {
                text(string(R.string.sticker_editor_text_size), Type.Subtitle) { margins(top = 10.dp) }
                sizeBar = slider(0.04f, 0.35f, textSize, { textSize = it }) {
                    // Размер применяется к выбранной подписи при отпускании — один шаг отмены.
                    val i = canvas.selected
                    if (i != null && canvas.content.texts.getOrNull(i)?.size != textSize) replaceText(i) { it.copy(size = textSize) }
                }
                selectedBox = hbox(MATCH, WRAP) {
                    button(string(R.string.sticker_editor_text_edit), filled = false) { canvas.selected?.let { editText(it) } }.apply { weight = 1f; margins(end = 8.dp) }
                    button(string(R.string.sticker_editor_text_delete), filled = false) {
                        canvas.selected?.let { i -> canvas.commit(canvas.content.copy(texts = canvas.content.texts.filterIndexed { n, _ -> n != i })); canvas.selected = null }
                    }.weight = 1f
                }
            }
            hint = text("", Type.Subtitle, MATCH) { color { it.muted }; margins(top = 10.dp) }
            hbox(MATCH, WRAP) {
                margins(top = 16.dp)
                undo = iconButton(R.drawable.ic_undo, string(R.string.sticker_editor_undo), { it.text }) { if (!busy) canvas.undo() }
                emoji = add(textField(context, "😀", pill = false), 88.dp, 48.dp) {
                    setSingleLine()
                    gravity = Gravity.CENTER
                    filters = arrayOf(InputFilter.LengthFilter(8))
                    margins(start = 8.dp, end = 8.dp)
                }
                save = button(string(R.string.sticker_editor_save)) { save() }.apply { weight = 1f }
            }
        }
        canvas.onChanged = { render() }
        buildTools()
        render()
    }

    private fun LinearLayout.slider(min: Float, max: Float, value: Float, onChange: (Float) -> Unit, onDone: () -> Unit = {}): SeekBar = add(SeekBar(context), MATCH, 44.dp) {
        this.max = 100
        progress = ((value - min) / (max - min) * 100).toInt()
        themed { p -> val t = android.content.res.ColorStateList.valueOf(p.accent); progressTintList = t; thumbTintList = t }
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) onChange(min + (max - min) * v / 100f) }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = onDone()
        })
    }

    /** У анимации (GIF, WebM) доступна только обрезка: рисунок к ней не применяется. */
    private fun buildTools() {
        val available = if (gif != null || webm != null) listOf(StickerEditorTool.MOVE) else StickerEditorTool.entries.toList()
        canvas.tool = StickerEditorTool.MOVE
        tools.removeAllViews()
        tools.addView(ChipRow(context, available.map {
            string(when (it) {
                StickerEditorTool.MOVE -> R.string.sticker_editor_tool_move
                StickerEditorTool.ERASE -> R.string.sticker_editor_tool_erase
                StickerEditorTool.DRAW -> R.string.sticker_editor_tool_draw
                StickerEditorTool.TEXT -> R.string.sticker_editor_tool_text
            })
        }, 0) { i -> canvas.tool = available[i]; render() })
        tools.visible = webm == null
        Theme.apply(tools)
    }

    private fun render() {
        val t = canvas.tool
        val ready = canvas.source != null
        empty.visible = !ready
        pick.text = string(if (ready) R.string.sticker_editor_change else R.string.sticker_editor_pick)
        spinner.visible = decoding
        webmHint.visible = webm != null
        brushBox.visible = t == StickerEditorTool.ERASE || t == StickerEditorTool.DRAW
        textBox.visible = t == StickerEditorTool.TEXT
        colors.visible = t == StickerEditorTool.DRAW || t == StickerEditorTool.TEXT
        val sel = canvas.selected?.let { canvas.content.texts.getOrNull(it) }
        selectedBox.visible = sel != null
        if (sel != null && !sizeBar.isPressed) { textSize = sel.size; sizeBar.progress = ((sel.size - 0.04f) / 0.31f * 100).toInt() }
        for (i in 0 until colors.childCount) colors.getChildAt(i).run {
            val on = tag == canvas.color
            background = oval(tag as Int).apply { setStroke(if (on) 3.dp else 1.dp, if (on) Theme.palette.accent else Theme.palette.line) }
        }
        hint.visible = webm == null
        hint.text = string(when (t) {
            StickerEditorTool.MOVE -> R.string.sticker_editor_hint_move
            StickerEditorTool.ERASE -> R.string.sticker_editor_hint_erase
            StickerEditorTool.DRAW -> R.string.sticker_editor_hint_draw
            StickerEditorTool.TEXT -> R.string.sticker_editor_hint_text
        })
        undo.alpha = if (canvas.history.isEmpty()) 0.35f else 1f
        save.alpha = if (ready && !busy && !decoding) 1f else 0.5f
        save.text = string(if (busy) R.string.sticker_editor_saving else R.string.sticker_editor_save)
    }

    private fun replaceText(i: Int, change: (StickerText) -> StickerText) =
        canvas.commit(canvas.content.copy(texts = canvas.content.texts.mapIndexed { n, t -> if (n == i) change(t) else t }))

    private fun pickColor(c: Int) {
        canvas.color = c
        canvas.selected?.let { i -> replaceText(i) { it.copy(color = c) } }
        render()
    }

    /** Новая подпись (index = null) или правка текста существующей. */
    private fun editText(index: Int?) {
        if (busy || canvas.source == null) return
        app.overlays.prompt(context, string(R.string.sticker_editor_add_text), index?.let { canvas.content.texts.getOrNull(it)?.text }.orEmpty(), string(R.string.sticker_editor_text_hint), string(R.string.common_done)) { value ->
            val v = value.trim()
            if (v.isEmpty()) return@prompt false
            if (index != null) { replaceText(index) { it.copy(text = v) }; return@prompt true }
            canvas.commit(canvas.content.copy(texts = canvas.content.texts + StickerText(v, 0.5f, 0.5f, textSize, canvas.color)))
            canvas.selected = canvas.content.texts.lastIndex
            true
        }
    }

    private suspend fun read(uri: Uri): ByteArray? = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }

    private fun load(block: suspend () -> Bitmap?) {
        decoding = true
        error.setOrHide(null)
        render()
        launch {
            val bitmap = try { block() } finally { decoding = false }
            if (bitmap == null) error.setOrHide(string(R.string.sticker_editor_pick_error))
            else { canvas.source = bitmap; buildTools() }
            render()
        }
    }

    private fun loadImage(uri: Uri) = load {
        // GIF читаем целиком: байты нужны и для первого кадра, и для экспорта.
        val bytes = read(uri)
        val anim = bytes?.let { withContext(Dispatchers.Default) { scanGifTimeline(it) } }
        val bitmap = withContext(Dispatchers.IO) { if (anim != null) renderGifFrame(bytes, anim.timesMs.first()) else decodeStickerSource(context, uri) }
        if (bitmap != null) { gif = if (anim != null) bytes else null; gifTimes = anim?.timesMs ?: emptyList(); webm = null }
        bitmap
    }

    private fun loadWebm(uri: Uri) = load {
        val bytes = read(uri)
        val ok = bytes != null && bytes.size >= 4 && bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() && bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
        if (!ok) return@load null
        webm = bytes
        gif = null
        gifTimes = emptyList()
        withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try { r.setDataSource(context, uri); r.getFrameAtTime(0) } catch (e: Exception) { null } finally { runCatching { r.release() } }
        } ?: Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
    }

    private fun save() {
        val src = canvas.source ?: return
        if (busy || decoding) return
        busy = true
        error.setOrHide(null)
        render()
        val mark = emoji.text.toString().trim()
        launch {
            try {
                val g = gif
                val w = webm
                if (w != null) vm.api.addStickerBytes(dest.packId, w, "sticker.webm", "video/webm", mark)
                else if (g != null) {
                    val bytes = withContext(Dispatchers.Default) { exportStickerGif(g, gifTimes, canvas.zoom, canvas.panX, canvas.panY) }
                    if (bytes == null) { error.setOrHide(string(R.string.sticker_editor_pick_error)); return@launch }
                    vm.api.addStickerBytes(dest.packId, bytes, "sticker.gif", "image/gif", mark)
                } else {
                    val bytes = withContext(Dispatchers.Default) {
                        val out = exportSticker(src, canvas.zoom, canvas.panX, canvas.panY, canvas.content)
                        encodeStickerWebp(out).also { out.recycle() }
                    }
                    vm.api.addStickerBytes(dest.packId, bytes, "sticker.webp", "image/webp", mark)
                }
                vm.notifyStickerPacksChanged()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.setOrHide(apiErrorText(context, e))
            } finally {
                busy = false
                if (!isDestroyed) render()
            }
        }
    }
}
