package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.PhotoEditLogic
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.textView
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot

/** Штрих кисти: точки в долях текущего (повёрнутого) изображения, толщина — доля ширины. */
private data class EditStroke(val color: Int, val width: Float, val points: List<Pair<Float, Float>>)

/** Надпись: центр в долях изображения, размер — доля ширины, подложка для читаемости. */
private data class EditLabel(val text: String, val x: Float, val y: Float, val size: Float, val color: Int, val background: Boolean)

enum class EditMode { CROP, DRAW, TEXT }

private val brushColors = intArrayOf(Color.WHITE, Color.BLACK, 0xFFE53935.toInt(), 0xFFFFC107.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt())

/** Paint надписи для изображения шириной [imageWidthPx] — один и тот же на экране и при экспорте. */
private fun labelPaint(l: EditLabel, imageWidthPx: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = l.color
    textSize = l.size * imageWidthPx
    typeface = Typeface.DEFAULT_BOLD
    textAlign = Paint.Align.CENTER
    if (!l.background) setShadowLayer(textSize * 0.08f, 0f, 0f, Color.argb(160, 0, 0, 0))
}

/** Строки надписи и её прямоугольник (в пикселях изображения шириной w и высотой h). */
private fun labelLayout(l: EditLabel, w: Float, h: Float): Pair<List<String>, RectF> {
    val paint = labelPaint(l, w)
    val lines = l.text.split('\n')
    val lineH = paint.fontSpacing
    val width = lines.maxOf { paint.measureText(it) }
    val pad = paint.textSize * 0.25f
    val cx = l.x * w; val cy = l.y * h
    val total = lineH * lines.size
    return lines to RectF(cx - width / 2 - pad, cy - total / 2 - pad, cx + width / 2 + pad, cy + total / 2 + pad)
}

private fun drawLabel(c: Canvas, l: EditLabel, w: Float, h: Float, offX: Float = 0f, offY: Float = 0f) {
    val paint = labelPaint(l, w)
    val (lines, rect) = labelLayout(l, w, h)
    rect.offset(offX, offY)
    if (l.background) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (l.color == Color.WHITE || l.color == 0xFFFFC107.toInt()) Color.argb(170, 0, 0, 0) else Color.argb(220, 255, 255, 255)
        }
        c.drawRoundRect(rect, paint.textSize * 0.25f, paint.textSize * 0.25f, bg)
    }
    var baseline = rect.top + paint.textSize * 0.25f - paint.fontMetrics.ascent
    for (line in lines) { c.drawText(line, rect.centerX(), baseline, paint); baseline += paint.fontSpacing }
}

private fun strokePath(s: EditStroke, ox: Float, oy: Float, w: Float, h: Float) = Path().apply {
    s.points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(ox + x * w, oy + y * h) else lineTo(ox + x * w, oy + y * h) }
    if (s.points.size == 1) lineTo(ox + s.points[0].first * w + 0.1f, oy + s.points[0].second * h)
}

private fun strokePaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color; style = Paint.Style.STROKE; strokeWidth = width
    strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
}

private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap =
    if (degrees == 0f) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(degrees) }, true)

/** Загрузка с учётом EXIF-поворота (иначе после сохранения без EXIF снимок ляжет набок). */
private fun loadForEdit(context: Context, uri: Uri, maxSide: Int = 2560): Bitmap? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val degrees = resolver.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    rotateBitmap(bmp, degrees)
}.getOrNull()

/**
 * #167: редактор фото перед отправкой (перенос на View, #253) — поворот на 90°, кадрирование
 * (рамка с углами, сдвиг), кисть (6 цветов, отмена), надписи (живой набор поверх фото, размер,
 * подложка, перетаскивание). «Готово» сохраняет JPEG в кэш и отдаёт его Uri; исходник не меняется.
 */
@SuppressLint("ViewConstructor")
class PhotoEditor(context: Context, private val scope: CoroutineScope, private val uri: Uri, private val initialMode: EditMode = EditMode.CROP, private val onEdited: (Uri) -> Unit) : Overlay(context) {
    override val cancelable: Boolean get() = !saving
    private var base: Bitmap? = null
    private var failed = false
    private var saving = false
    private var crop = PhotoEditLogic.FULL
    private val strokes = ArrayList<EditStroke>()
    private val labels = ArrayList<EditLabel>()
    private var selected: Int? = null
    private var editing: Int? = null
    private var caretOn = true
    private var caretJob: Job? = null
    private var live: EditStroke? = null
    private var mode = initialMode
    private var color = brushColors[2]

    private lateinit var canvas: EditCanvas
    private lateinit var status: FrameLayout
    private lateinit var labelBar: LinearLayout
    private lateinit var hint: TextView
    private lateinit var sizeBar: SeekBar
    private lateinit var bgBtn: ImageView
    private lateinit var colors: LinearLayout
    private lateinit var tools: Map<EditMode, ImageView>
    private lateinit var undo: ImageView
    private lateinit var hidden: EditText

    override fun buildContent(): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            insetsPadding(top = true, bottom = true, ime = true)
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(8.dp, 8.dp, 8.dp, 8.dp) }
        top.addView(context.textView(context.getString(R.string.common_cancel), Type.Tab).apply {
            setTextColor(Color.WHITE); setPadding(12.dp, 10.dp, 12.dp, 10.dp)
            setOnClickListener { if (!saving) dismiss() }
        })
        root.addView(top)
        val area = FrameLayout(context).apply { setPadding(16.dp, 16.dp, 16.dp, 16.dp) }
        canvas = EditCanvas(context)
        area.addView(canvas, FrameLayout.LayoutParams(MATCH, MATCH))
        status = FrameLayout(context)
        area.addView(status, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(area, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // Панель выделенной надписи: размер, подложка, правка, удаление.
        labelBar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8.dp, 0, 8.dp, 0) }
        sizeBar = SeekBar(context).apply {
            max = 220
            progressTintList = ColorStateList.valueOf(Color.WHITE); thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val i = selected ?: return
                    if (fromUser && i in labels.indices) { labels[i] = labels[i].copy(size = 0.03f + p / 1000f); canvas.invalidate() }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        labelBar.addView(sizeBar, LinearLayout.LayoutParams(0, WRAP, 1f))
        bgBtn = tool(R.drawable.ic_format, R.string.photo_edit_text_bg) { selected?.let { i -> labels[i] = labels[i].copy(background = !labels[i].background); refresh() } }
        labelBar.addView(bgBtn, LinearLayout.LayoutParams(44.dp, 44.dp))
        labelBar.addView(tool(R.drawable.ic_edit, R.string.photo_edit_text_edit) { selected?.let { startEditing(it) } }, LinearLayout.LayoutParams(44.dp, 44.dp))
        labelBar.addView(tool(R.drawable.ic_trash, R.string.photo_edit_text_delete) {
            selected?.let { i -> if (editing == i) stopEditing(keep = false); if (i in labels.indices) labels.removeAt(i); selected = null; refresh() }
        }, LinearLayout.LayoutParams(44.dp, 44.dp))
        root.addView(labelBar, LinearLayout.LayoutParams(MATCH, WRAP))
        hint = context.textView(context.getString(R.string.photo_edit_text_hint), Type.Caption).apply { setTextColor(Color.GRAY); setPadding(16.dp, 4.dp, 16.dp, 4.dp) }
        root.addView(hint, LinearLayout.LayoutParams(MATCH, WRAP))

        colors = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(16.dp, 4.dp, 16.dp, 4.dp) }
        for (c in brushColors) colors.addView(View(context).apply {
            tag = c
            setOnClickListener {
                color = c
                selected?.takeIf { mode == EditMode.TEXT && it in labels.indices }?.let { i -> labels[i] = labels[i].copy(color = c) }
                refresh()
            }
        }, LinearLayout.LayoutParams(30.dp, 30.dp).apply { marginStart = 10.dp; marginEnd = 10.dp })
        root.addView(colors, LinearLayout.LayoutParams(MATCH, WRAP))

        // Скрытое поле: держит клавиатуру и пишет текст в редактируемую надпись (видна на фото).
        hidden = EditText(context).apply {
            alpha = 0f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, _, _ -> stopEditing(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable) {
                    val i = editing ?: return
                    if (i in labels.indices) { labels[i] = labels[i].copy(text = e.toString().take(200)); canvas.invalidate() }
                }
            })
        }
        root.addView(hidden, LinearLayout.LayoutParams(1.dp, 1.dp))

        val bottom = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8.dp, 8.dp, 8.dp, 8.dp) }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        tools = mapOf(
            EditMode.CROP to tool(R.drawable.ic_crop, R.string.photo_edit_crop) { stopEditing(); mode = EditMode.CROP; refresh() },
            EditMode.DRAW to tool(R.drawable.ic_brush, R.string.photo_edit_draw) { stopEditing(); mode = EditMode.DRAW; refresh() },
            EditMode.TEXT to tool(R.drawable.ic_text, R.string.photo_edit_text) { mode = EditMode.TEXT; refresh() },
        )
        for (t in tools.values) row.addView(t, LinearLayout.LayoutParams(0, 48.dp, 1f))
        row.addView(tool(R.drawable.ic_rotate, R.string.photo_edit_rotate) { rotate() }, LinearLayout.LayoutParams(0, 48.dp, 1f))
        undo = tool(R.drawable.ic_undo, R.string.photo_edit_undo) { if (strokes.isNotEmpty()) { strokes.removeAt(strokes.lastIndex); refresh() } }
        row.addView(undo, LinearLayout.LayoutParams(0, 48.dp, 1f))
        bottom.addView(row, LinearLayout.LayoutParams(0, WRAP, 1f))
        // «Готово» — круглая кнопка в правом нижнем углу (как в Telegram).
        bottom.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_check); scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(Color.BLACK)
            background = oval(Color.WHITE)
            contentDescription = context.getString(R.string.video_trim_apply)
            setOnClickListener { if (!saving && base != null) { stopEditing(); save() } }
        }, LinearLayout.LayoutParams(52.dp, 52.dp))
        root.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP))

        onDismiss = { caretJob?.cancel() }
        refresh()
        scope.launch {
            base = withContext(Dispatchers.IO) { loadForEdit(context, uri) }
            if (base == null) failed = true
            refresh()
        }
        return root
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private fun tool(icon: Int, desc: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon); scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        contentDescription = context.getString(desc)
        setOnClickListener { onClick() }
    }

    private fun refresh() {
        status.removeAllViews()
        when {
            failed -> status.addView(context.textView(context.getString(R.string.photo_edit_failed), Type.Body).apply { setTextColor(Color.WHITE); gravity = Gravity.CENTER },
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            base == null || saving -> status.addView(ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(Color.WHITE) },
                FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        }
        canvas.visibility = if (base != null && !saving && !failed) View.VISIBLE else View.INVISIBLE
        for ((m, v) in tools) v.imageTintList = ColorStateList.valueOf(if (m == mode) Color.WHITE else Color.GRAY)
        undo.imageTintList = ColorStateList.valueOf(if (strokes.isNotEmpty()) Color.WHITE else Color.GRAY)
        val sel = selected?.takeIf { it in labels.indices && mode == EditMode.TEXT }
        labelBar.visibility = if (sel != null) View.VISIBLE else View.GONE
        hint.visibility = if (mode == EditMode.TEXT && sel == null) View.VISIBLE else View.GONE
        if (sel != null) {
            sizeBar.progress = ((labels[sel].size - 0.03f) * 1000).toInt()
            bgBtn.imageTintList = ColorStateList.valueOf(if (labels[sel].background) Color.WHITE else Color.GRAY)
        }
        colors.visibility = if (mode != EditMode.CROP) View.VISIBLE else View.GONE
        for (i in 0 until colors.childCount) {
            val v = colors.getChildAt(i); val c = v.tag as Int
            val active = if (sel != null) labels[sel].color == c else c == color
            v.background = oval(c).apply { setStroke(if (active) 3.dp else 1.dp, if (active) Color.WHITE else Color.GRAY) }
        }
        canvas.invalidate()
    }

    private fun startEditing(i: Int) {
        if (editing != null && editing != i) stopEditing()
        editing = i; selected = i
        hidden.setText(labels[i].text); hidden.setSelection(hidden.text.length)
        showKeyboard(hidden)
        caretJob?.cancel()
        caretJob = scope.launch { while (isActive) { caretOn = !caretOn; canvas.invalidate(); delay(530) } }
        refresh()
    }

    /** Закончить набор: пустая надпись удаляется. */
    private fun stopEditing(keep: Boolean = true) {
        val i = editing ?: return
        editing = null
        caretJob?.cancel(); caretOn = true
        hideKeyboard(hidden)
        if (keep && i in labels.indices && labels[i].text.isBlank()) { labels.removeAt(i); selected = null }
        refresh()
    }

    private fun rotate() {
        val b = base ?: return
        if (saving) return
        base = rotateBitmap(b, 90f)
        crop = PhotoEditLogic.rotateRect(crop)
        val k = b.width.toFloat() / b.height
        for (i in strokes.indices) strokes[i] = strokes[i].let { s -> s.copy(points = s.points.map { (x, y) -> PhotoEditLogic.rotatePoint(x, y) }, width = s.width * k) }
        // Надпись остаётся горизонтальной; размер — доля новой ширины.
        for (i in labels.indices) labels[i] = labels[i].let { l -> val (x, y) = PhotoEditLogic.rotatePoint(l.x, l.y); l.copy(x = x, y = y, size = l.size * k) }
        refresh()
    }

    private fun save() {
        val b = base ?: return
        saving = true
        refresh()
        scope.launch {
            val out = withContext(Dispatchers.Default) {
                runCatching {
                    val bmp = b.copy(Bitmap.Config.ARGB_8888, true)
                    val c = Canvas(bmp)
                    val w = b.width.toFloat(); val h = b.height.toFloat()
                    for (s in strokes) c.drawPath(strokePath(s, 0f, 0f, w, h), strokePaint(s.color, s.width * w))
                    for (l in labels) if (l.text.isNotBlank()) drawLabel(c, l, w, h)
                    val x = (crop.left * b.width).toInt().coerceIn(0, b.width - 1)
                    val y = (crop.top * b.height).toInt().coerceIn(0, b.height - 1)
                    val cw = (crop.width * b.width).toInt().coerceIn(1, b.width - x)
                    val ch = (crop.height * b.height).toInt().coerceIn(1, b.height - y)
                    val result = Bitmap.createBitmap(bmp, x, y, cw, ch)
                    val file = File(context.cacheDir, "shared/${System.nanoTime()}/edited.jpg").apply { parentFile?.mkdirs() }
                    FileOutputStream(file).use { result.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    file
                }.getOrNull()
            }
            saving = false
            if (out != null) {
                dismiss()
                onEdited(androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out))
            } else { failed = true; refresh() }
        }
    }

    /** Холст: фото вписано по центру, штрихи, надписи, затемнение вне рамки кадрирования. */
    @SuppressLint("ViewConstructor")
    private inner class EditCanvas(context: Context) : View(context) {
        private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val shade = Paint().apply { color = Color.argb(140, 0, 0, 0) }
        private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f.dp }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val dash = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 2f.dp; color = Color.WHITE; pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f) }
        private val dst = RectF()
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        /** Прямоугольник изображения внутри холста. */
        private fun fit(): RectF {
            val b = base ?: return dst.apply { setEmpty() }
            val s = minOf(width / b.width.toFloat(), height / b.height.toFloat())
            val w = b.width * s; val h = b.height * s
            dst.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
            return dst
        }

        override fun onDraw(c: Canvas) {
            val b = base ?: return
            val r = fit()
            c.drawBitmap(b, null, r, bmpPaint)
            for (s in strokes + listOfNotNull(live)) c.drawPath(strokePath(s, r.left, r.top, r.width(), r.height()), strokePaint(s.color, s.width * r.width()))
            labels.forEachIndexed { i, l0 ->
                // Набираемая надпись — с курсором (пустая — только курсор).
                val l = if (i == editing) l0.copy(text = l0.text + if (caretOn) "|" else " ") else l0
                drawLabel(c, l, r.width(), r.height(), r.left, r.top)
                if (mode == EditMode.TEXT && i == selected) c.drawRect(labelLayout(l, r.width(), r.height()).second.apply { offset(r.left, r.top) }, dash)
            }
            val l = r.left + crop.left * r.width(); val t = r.top + crop.top * r.height()
            val rr = r.left + crop.right * r.width(); val bt = r.top + crop.bottom * r.height()
            c.drawRect(r.left, r.top, r.right, t, shade)
            c.drawRect(r.left, bt, r.right, r.bottom, shade)
            c.drawRect(r.left, t, l, bt, shade)
            c.drawRect(rr, t, r.right, bt, shade)
            if (mode == EditMode.CROP) {
                c.drawRect(l, t, rr, bt, frame)
                for ((cx, cy) in listOf(l to t, rr to t, l to bt, rr to bt)) c.drawCircle(cx, cy, 7f.dp, dot)
            }
        }

        private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
        private var corner: PhotoEditLogic.Corner? = null
        private var moving = false
        private var dragged = false
        private var hit: Int? = null

        private fun norm(x: Float, y: Float): Pair<Float, Float> { val r = fit(); return (x - r.left) / r.width() to (y - r.top) / r.height() }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (base == null || saving) return false
            val r = fit()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; dragged = false
                    val (nx, ny) = norm(e.x, e.y)
                    when (mode) {
                        EditMode.CROP -> {
                            corner = PhotoEditLogic.cornerAt(crop, nx, ny, 28f.dp / r.width())
                            moving = corner == null && nx in crop.left..crop.right && ny in crop.top..crop.bottom
                        }
                        EditMode.DRAW -> live = EditStroke(color, 0.012f, listOf(nx to ny))
                        EditMode.TEXT -> {
                            val rects = labels.map { l -> labelLayout(l, r.width(), r.height()).second.let { PhotoEditLogic.NRect(it.left / r.width(), it.top / r.height(), it.right / r.width(), it.bottom / r.height()) } }
                            hit = PhotoEditLogic.hitTop(rects, nx, ny)
                        }
                    }
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.x - lastX) / r.width(); val dy = (e.y - lastY) / r.height()
                    if (!dragged && hypot(e.x - downX, e.y - downY) > slop) dragged = true
                    when (mode) {
                        EditMode.CROP -> {
                            val c = corner
                            crop = when { c != null -> PhotoEditLogic.dragCorner(crop, c, dx, dy); moving -> PhotoEditLogic.move(crop, dx, dy); else -> crop }
                        }
                        EditMode.DRAW -> live = live?.let { it.copy(points = it.points + norm(e.x, e.y)) }
                        EditMode.TEXT -> hit?.takeIf { dragged && it in labels.indices }?.let { i ->
                            val l = labels[i]
                            val (nx, ny) = PhotoEditLogic.moveCenter(l.x, l.y, dx, dy)
                            labels[i] = l.copy(x = nx, y = ny); selected = i
                        }
                    }
                    lastX = e.x; lastY = e.y
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    if (mode == EditMode.DRAW) { live?.let { strokes.add(it) }; live = null; refresh() }
                    if (mode == EditMode.TEXT && !dragged) {
                        val h = hit
                        val (nx, ny) = norm(e.x, e.y)
                        when {
                            h != null -> if (selected == h) startEditing(h) else { if (editing != null && editing != h) stopEditing(); selected = h; refresh() }
                            editing != null -> stopEditing() // тап мимо — закончить набор
                            nx in 0f..1f && ny in 0f..1f -> {
                                labels.add(EditLabel("", nx, ny, 0.08f, color, background = false))
                                startEditing(labels.lastIndex)
                            }
                        }
                    } else if (mode == EditMode.TEXT) refresh()
                    corner = null; moving = false
                }
                MotionEvent.ACTION_CANCEL -> { live = null; corner = null; moving = false; invalidate() }
            }
            return true
        }
    }
}
