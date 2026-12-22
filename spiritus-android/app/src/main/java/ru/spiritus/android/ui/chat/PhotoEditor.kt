package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.FileProvider
import android.media.ExifInterface
import java.io.File
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.PhotoEditLogic
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.onTextChanged

/** Штрих кисти: точки в долях текущего (повёрнутого) изображения, толщина — доля ширины. */
private class EditStroke(val color: Int, val width: Float, val points: MutableList<PointF>) {
    fun draw(c: Canvas, w: Float, h: Float, dx: Float, dy: Float) {
        val path = Path()
        points.forEachIndexed { i, p -> if (i == 0) path.moveTo(dx + p.x * w, dy + p.y * h) else path.lineTo(dx + p.x * w, dy + p.y * h) }
        // Одиночное касание — точка: у линии нулевой длины круглого конца может не быть.
        if (points.size == 1) path.lineTo(dx + points[0].x * w + 0.1f, dy + points[0].y * h)
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).also {
            it.color = color
            it.style = Paint.Style.STROKE
            it.strokeWidth = width * w
            it.strokeCap = Paint.Cap.ROUND
            it.strokeJoin = Paint.Join.ROUND
        })
    }
}

/** Надпись: центр в долях изображения, размер — доля ширины, подложка для читаемости. */
private data class EditLabel(val text: String, val x: Float, val y: Float, val size: Float, val color: Int, val background: Boolean) {
    private fun paint(w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.color = color
        it.textSize = size * w
        it.typeface = Typeface.DEFAULT_BOLD
        it.textAlign = Paint.Align.CENTER
        if (!background) it.setShadowLayer(it.textSize * 0.08f, 0f, 0f, 0xA0000000.toInt())
    }

    /** Прямоугольник надписи в пикселях изображения w×h. */
    fun rect(w: Float, h: Float): RectF {
        val p = paint(w)
        val lines = text.split('\n')
        val half = lines.maxOf { p.measureText(it) } / 2 + p.textSize * 0.25f
        val tall = p.fontSpacing * lines.size / 2 + p.textSize * 0.25f
        return RectF(x * w - half, y * h - tall, x * w + half, y * h + tall)
    }

    fun draw(c: Canvas, w: Float, h: Float, dx: Float, dy: Float) {
        val p = paint(w)
        val r = rect(w, h).apply { offset(dx, dy) }
        if (background) c.drawRoundRect(r, p.textSize * 0.25f, p.textSize * 0.25f, Paint(Paint.ANTI_ALIAS_FLAG).also {
            it.color = if (color == Color.WHITE || color == YELLOW) 0xAA000000.toInt() else 0xDCFFFFFF.toInt()
        })
        var y = r.top + p.textSize * 0.25f - p.fontMetrics.ascent
        for (line in text.split('\n')) { c.drawText(line, r.centerX(), y, p); y += p.fontSpacing }
    }
}

private const val YELLOW = 0xFFFFC107.toInt()
private val brushColors = intArrayOf(Color.WHITE, Color.BLACK, 0xFFE53935.toInt(), YELLOW, 0xFF43A047.toInt(), 0xFF1E88E5.toInt())

private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap =
    if (degrees == 0f) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(degrees) }, true)

private fun rotationOf(exif: ExifInterface): Int = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
    ExifInterface.ORIENTATION_ROTATE_90 -> 90
    ExifInterface.ORIENTATION_ROTATE_180 -> 180
    ExifInterface.ORIENTATION_ROTATE_270 -> 270
    else -> 0
}

/** Загрузка с учётом EXIF-поворота: в сохранённом файле EXIF не будет, и снимок лёг бы набок. */
private fun loadForEdit(context: Context, uri: Uri): Bitmap? = runCatching {
    val bmp = decodeSampled({ context.contentResolver.openInputStream(uri) }, 2560) ?: return null
    val turn = context.contentResolver.openInputStream(uri)?.use { rotationOf(ExifInterface(it)) } ?: 0
    rotateBitmap(bmp, turn.toFloat())
}.getOrNull()

/**
 * Редактор фото перед отправкой (#167): кадрирование, поворот на 90°, кисть, надписи с живым набором
 * поверх снимка. «Готово» сохраняет JPEG в кэш и отдаёт его Uri, исходный файл не меняется.
 */
@SuppressLint("ViewConstructor")
class PhotoEditor(private val screen: AppScreen, private val uri: Uri, private val onEdited: (Uri) -> Unit) : Overlay(screen.context) {
    private enum class Mode { CROP, DRAW, TEXT }

    private var base: Bitmap? = null
    private var crop = PhotoEditLogic.FULL
    private val strokes = mutableListOf<EditStroke>()
    private val labels = mutableListOf<EditLabel>()
    private var live: EditStroke? = null
    private var selected = -1
    private var editing = -1
    private var mode = Mode.CROP
    private var brush = brushColors[2]
    private var busy = true

    private lateinit var canvas: EditCanvas
    private lateinit var spinner: View
    private lateinit var failed: TextView
    private lateinit var colors: LinearLayout
    private lateinit var textTools: LinearLayout
    private lateinit var textHint: TextView
    private lateinit var sizeBar: SeekBar
    private lateinit var fill: ImageView
    private lateinit var input: EditText
    private lateinit var modeButtons: Map<Mode, ImageView>
    private lateinit var undo: ImageView

    override val cancelable: Boolean get() = !busy || base == null
    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    override fun buildContent(): View = context.vbox {
        setBackgroundColor(Color.BLACK)
        insetsPadding(top = true, bottom = true)
        hbox(MATCH, 48.dp) {
            text(context.getString(R.string.common_cancel), Type.Menu) { pad(16.dp, 12.dp); color { Color.WHITE }; setOnClickListener { if (cancelable) dismiss() } }
        }
        val area = FrameLayout(context)
        canvas = EditCanvas()
        area.addView(canvas, FrameLayout.LayoutParams(MATCH, MATCH))
        spinner = context.progress()
        area.addView(spinner, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        failed = area.text(context.getString(R.string.photo_edit_failed), Type.Body) { color { Color.WHITE }; (layoutParams as FrameLayout.LayoutParams).gravity = Gravity.CENTER; visible = false }
        // Невидимое поле держит клавиатуру; текст виден прямо на снимке.
        input = EditText(context).apply {
            alpha = 0f
            background = null
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(InputFilter.LengthFilter(200))
            setOnEditorActionListener { _, _, _ -> finishText(); true }
            onTextChanged { v -> labels.getOrNull(editing)?.let { labels[editing] = it.copy(text = v); canvas.invalidate() } }
        }
        area.addView(input, FrameLayout.LayoutParams(1.dp, 1.dp))
        add(area, MATCH, 0) { weight = 1f; margins(16.dp, 8.dp, 16.dp, 8.dp) }

        textHint = text(context.getString(R.string.photo_edit_text_hint), Type.Subtitle) { pad(16.dp, 8.dp); color { 0xFFAAAAAA.toInt() } }
        textTools = hbox(MATCH, 48.dp) {
            pad(8.dp, 0)
            sizeBar = add(SeekBar(context), 0, 48.dp) {
                weight = 1f
                max = 220
                progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                thumbTintList = progressTintList
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) change { it.copy(size = 0.03f + v / 1000f) } }
                    override fun onStartTrackingTouch(s: SeekBar) = Unit
                    override fun onStopTrackingTouch(s: SeekBar) = Unit
                })
            }
            fill = iconButton(R.drawable.ic_format, context.getString(R.string.photo_edit_text_bg), { Color.WHITE }) { change { it.copy(background = !it.background) } }
            iconButton(R.drawable.ic_edit, context.getString(R.string.photo_edit_text_edit), { Color.WHITE }) { if (selected >= 0) startText(selected) }
            iconButton(R.drawable.ic_trash, context.getString(R.string.photo_edit_text_delete), { Color.WHITE }) {
                if (selected in labels.indices) { stopInput(); labels.removeAt(selected); selected = -1; render() }
            }
        }
        colors = hbox(MATCH, 48.dp) {
            gravity = Gravity.CENTER
            for (c in brushColors) {
                val cell = FrameLayout(context)
                cell.addView(View(context), FrameLayout.LayoutParams(30.dp, 30.dp, Gravity.CENTER))
                cell.setOnClickListener { brush = c; if (selected >= 0) change { it.copy(color = c) } else render() }
                add(cell, 0, 48.dp) { weight = 1f }
            }
        }
        hbox(MATCH, 64.dp) {
            pad(8.dp, 0, 12.dp, 0)
            val tools = hbox(0, 48.dp) { weight = 1f }
            fun tool(icon: Int, label: Int, action: () -> Unit) = tools.iconButton(icon, context.getString(label), { Color.WHITE }) { action() }.apply { weight = 1f }
            modeButtons = mapOf(
                Mode.CROP to tool(R.drawable.ic_crop, R.string.photo_edit_crop) { finishText(); mode = Mode.CROP; render() },
                Mode.DRAW to tool(R.drawable.ic_brush, R.string.photo_edit_draw) { finishText(); mode = Mode.DRAW; render() },
                Mode.TEXT to tool(R.drawable.ic_text, R.string.photo_edit_text) { mode = Mode.TEXT; render() },
            )
            tool(R.drawable.ic_rotate, R.string.photo_edit_rotate) { rotate() }
            undo = tool(R.drawable.ic_undo, R.string.photo_edit_undo) { strokes.removeLastOrNull(); render() }
            add(ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                scaleType = ImageView.ScaleType.CENTER
                background = oval(Theme.palette.brand)
                imageTintList = android.content.res.ColorStateList.valueOf(Theme.palette.onBrand)
                contentDescription = context.getString(R.string.video_trim_apply)
                setOnClickListener { save() }
            }, 52.dp, 52.dp)
        }
        render()
        screen.launch {
            base = withContext(Dispatchers.IO) { loadForEdit(context, uri) }
            busy = false
            failed.visible = base == null
            render()
        }
    }

    private fun change(f: (EditLabel) -> EditLabel) { labels.getOrNull(selected)?.let { labels[selected] = f(it) }; render() }

    private fun render() {
        spinner.visible = busy
        for ((m, b) in modeButtons) b.alpha = if (m == mode) 1f else 0.45f
        undo.alpha = if (strokes.isEmpty()) 0.45f else 1f
        val label = labels.getOrNull(selected)?.takeIf { mode == Mode.TEXT }
        textTools.visible = label != null
        textHint.visible = mode == Mode.TEXT && label == null
        colors.visible = mode != Mode.CROP
        if (label != null) { sizeBar.progress = ((label.size - 0.03f) * 1000).toInt(); fill.alpha = if (label.background) 1f else 0.45f }
        val active = label?.color ?: brush
        brushColors.forEachIndexed { i, c ->
            (colors.getChildAt(i) as FrameLayout).getChildAt(0).background = roundRect(c, 15f.dp, if (c == active) Color.WHITE else Color.GRAY, if (c == active) 3.dp else 1.dp)
        }
        canvas.invalidate()
    }

    private fun startText(i: Int) {
        // Сначала снять индекс: установка текста вызывает слушатель поля.
        editing = -1
        selected = i
        input.setText(labels[i].text)
        input.setSelection(input.text.length)
        editing = i
        showKeyboard(input)
        render()
    }

    private fun stopInput() { editing = -1; hideKeyboard(input); input.clearFocus() }

    private fun finishText() {
        val i = editing
        if (i < 0) return
        stopInput()
        if (labels.getOrNull(i)?.text?.isBlank() == true) { labels.removeAt(i); selected = -1 }
        render()
    }

    private fun rotate() {
        val b = base ?: return
        if (busy) return
        finishText()
        val k = b.width.toFloat() / b.height
        base = rotateBitmap(b, 90f)
        crop = PhotoEditLogic.rotateRect(crop)
        fun turn(x: Float, y: Float) = PhotoEditLogic.rotatePoint(x, y)
        // Толщина и размер — доли ширины, а ширина поменялась местами с высотой. Надпись остаётся горизонтальной.
        strokes.replaceAll { s -> EditStroke(s.color, s.width * k, s.points.map { p -> turn(p.x, p.y).let { PointF(it.first, it.second) } }.toMutableList()) }
        labels.replaceAll { l -> turn(l.x, l.y).let { l.copy(x = it.first, y = it.second, size = l.size * k) } }
        render()
    }

    private fun save() {
        val b = base ?: return
        if (busy) return
        finishText()
        busy = true
        render()
        screen.launch {
            val out = withContext(Dispatchers.Default) {
                runCatching {
                    val full = b.copy(Bitmap.Config.ARGB_8888, true)
                    val c = Canvas(full)
                    val w = b.width.toFloat()
                    val h = b.height.toFloat()
                    for (s in strokes) s.draw(c, w, h, 0f, 0f)
                    for (l in labels) l.draw(c, w, h, 0f, 0f)
                    val x = (crop.left * w).toInt().coerceIn(0, b.width - 1)
                    val y = (crop.top * h).toInt().coerceIn(0, b.height - 1)
                    val result = Bitmap.createBitmap(full, x, y, (crop.width * w).toInt().coerceIn(1, b.width - x), (crop.height * h).toInt().coerceIn(1, b.height - y))
                    File(context.cacheDir, "shared/${System.nanoTime()}/edited.jpg").apply {
                        parentFile?.mkdirs()
                        outputStream().use { result.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    }
                }.getOrNull()
            }
            busy = false
            render()
            if (out == null) { screen.app.toast(context.getString(R.string.photo_edit_failed)); return@launch }
            dismiss()
            onEdited(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private inner class EditCanvas : View(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val img = RectF()
        private var corner: PhotoEditLogic.Corner? = null
        private var moving = false
        private var hit = -1
        private var dragged = false
        private var downX = 0f
        private var downY = 0f
        private var lastX = 0f
        private var lastY = 0f

        private fun fit(b: Bitmap) {
            val k = minOf(width.toFloat() / b.width, height.toFloat() / b.height)
            val w = b.width * k
            val h = b.height * k
            img.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        }

        override fun onDraw(c: Canvas) {
            val b = base ?: return
            fit(b)
            c.drawBitmap(b, null, img, Paint(Paint.FILTER_BITMAP_FLAG))
            val w = img.width()
            val h = img.height()
            c.save()
            c.clipRect(img)
            for (s in strokes) s.draw(c, w, h, img.left, img.top)
            live?.draw(c, w, h, img.left, img.top)
            c.restore()
            labels.forEachIndexed { i, l0 ->
                val caret = android.os.SystemClock.uptimeMillis() / 530 % 2 == 0L
                val l = if (i == editing) l0.copy(text = l0.text + if (caret) "|" else "\u200A") else l0
                l.draw(c, w, h, img.left, img.top)
                if (mode == Mode.TEXT && i == selected) c.drawRect(l.rect(w, h).apply { offset(img.left, img.top) }, Paint().apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f.dp
                    color = Color.WHITE
                    pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
                })
            }
            if (editing >= 0) postInvalidateDelayed(530)
            val r = RectF(img.left + crop.left * w, img.top + crop.top * h, img.left + crop.right * w, img.top + crop.bottom * h)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = 0x8C000000.toInt()
            c.drawRect(img.left, img.top, img.right, r.top, p)
            c.drawRect(img.left, r.bottom, img.right, img.bottom, p)
            c.drawRect(img.left, r.top, r.left, r.bottom, p)
            c.drawRect(r.right, r.top, img.right, r.bottom, p)
            if (mode == Mode.CROP) {
                p.color = Color.WHITE
                for (x in floatArrayOf(r.left, r.right)) for (y in floatArrayOf(r.top, r.bottom)) c.drawCircle(x, y, 7f.dp, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2f.dp
                c.drawRect(r, p)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (base == null || busy || img.width() <= 0) return false
            val w = img.width()
            val h = img.height()
            val x = (e.x - img.left) / w
            val y = (e.y - img.top) / h
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                    dragged = false
                    when (mode) {
                        Mode.CROP -> {
                            corner = PhotoEditLogic.cornerAt(crop, x, y, 28f.dp / w)
                            moving = corner == null && x in crop.left..crop.right && y in crop.top..crop.bottom
                        }
                        Mode.DRAW -> live = EditStroke(brush, 0.012f, mutableListOf(PointF(x, y)))
                        Mode.TEXT -> hit = PhotoEditLogic.hitTop(labels.map { l -> l.rect(w, h).let { PhotoEditLogic.NRect(it.left / w, it.top / h, it.right / w, it.bottom / h) } }, x, y) ?: -1
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.x - lastX) / w
                    val dy = (e.y - lastY) / h
                    lastX = e.x; lastY = e.y
                    if (hypot(e.x - downX, e.y - downY) > slop) dragged = true
                    when (mode) {
                        Mode.CROP -> { val c = corner; crop = if (c != null) PhotoEditLogic.dragCorner(crop, c, dx, dy) else if (moving) PhotoEditLogic.move(crop, dx, dy) else crop }
                        Mode.DRAW -> live?.points?.add(PointF(x, y))
                        Mode.TEXT -> if (dragged && hit in labels.indices) {
                            val l = labels[hit]
                            val (nx, ny) = PhotoEditLogic.moveCenter(l.x, l.y, dx, dy)
                            labels[hit] = l.copy(x = nx, y = ny)
                            if (selected != hit) { selected = hit; render() }
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    live?.let { strokes += it }
                    live = null
                    if (mode == Mode.TEXT && !dragged) tapText(x, y)
                    render()
                }
                MotionEvent.ACTION_CANCEL -> live = null
            }
            invalidate()
            return true
        }

        /** По надписи — выделить, по выделенной — править, мимо — закончить набор или поставить новую. */
        private fun tapText(x: Float, y: Float) = when {
            hit in labels.indices && selected == hit -> if (editing != hit) startText(hit) else Unit
            hit in labels.indices -> { val target = labels[hit]; finishText(); selected = labels.indexOf(target) }
            editing >= 0 -> finishText()
            x in 0f..1f && y in 0f..1f -> { labels += EditLabel("", x, y, 0.08f, brush, background = false); startText(labels.lastIndex) }
            else -> Unit
        }
    }
}
