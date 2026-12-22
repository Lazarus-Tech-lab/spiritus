package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.Layout
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.CharacterStyle
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.ParagraphStyle
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import ru.spiritus.android.core.RichKind
import ru.spiritus.android.core.RichMarkdown
import ru.spiritus.android.core.RichSpan

// =====================================================================================
// #243: поле ввода на системном EditText — стили видны сразу (span'ы), служебных символов нет,
// на сервер уходит разметка TextStyles. Вставка медиа с клавиатуры — InputConnectionCompat,
// проверка правописания и откат автокоррекции — системные (SuggestionSpan у EditText).
// =====================================================================================

/**
 * Всё оформление поля в одном месте — задел на доработку визуала: новые параметры добавляются
 * сюда и в [rememberComposerStyle], а [RichEditText.applyStyle] и span'ы их подхватывают.
 */
data class ComposerStyle(
    val textColor: Int,
    val hintColor: Int,
    val cursorColor: Int,
    val selectionColor: Int,
    val textSizeSp: Float,
    val lineHeightPx: Int,
    val paddingTopPx: Int,
    val paddingBottomPx: Int,
    val codeBackground: Int,
    val spoilerBackground: Int,
    val quoteStripe: Int,
    val linkColor: Int,
    val quoteMarginPx: Int,
    val quoteStripePx: Int,
    val cursorWidthPx: Int,
    val typeface: Typeface? = null,
    val monoTypeface: Typeface = Typeface.MONOSPACE,
)

/** Стиль поля из темы: те же цвета и шрифт, что были у Compose-поля (bodyLarge, отступ 14 dp). */
@Composable
fun rememberComposerStyle(): ComposerStyle {
    val cs = MaterialTheme.colorScheme
    val body = MaterialTheme.typography.bodyLarge
    val density = LocalDensity.current
    return remember(cs, body, density) {
        with(density) {
            ComposerStyle(
                textColor = cs.onSurface.toArgb(),
                hintColor = cs.onSurfaceVariant.toArgb(),
                cursorColor = cs.primary.toArgb(),
                selectionColor = cs.primary.copy(alpha = 0.3f).toArgb(),
                textSizeSp = body.fontSize.value,
                lineHeightPx = body.lineHeight.roundToPx(),
                paddingTopPx = 14.dp.roundToPx(),
                paddingBottomPx = 14.dp.roundToPx(),
                codeBackground = cs.onSurface.copy(alpha = 0.10f).toArgb(),
                spoilerBackground = cs.onSurface.copy(alpha = 0.22f).toArgb(),
                quoteStripe = cs.primary.toArgb(),
                linkColor = cs.primary.toArgb(),
                quoteMarginPx = 12.dp.roundToPx(),
                quoteStripePx = 3.dp.roundToPx(),
                cursorWidthPx = 2.dp.roundToPx(),
            )
        }
    }
}

private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())

// ---------------- span'ы поля (свои классы — чтобы отличать от span'ов IME и вставки) ----------------

internal interface RichMark {
    val kind: RichKind
    val url: String? get() = null
}

internal class RichBoldSpan : StyleSpan(Typeface.BOLD), RichMark { override val kind get() = RichKind.BOLD }
internal class RichItalicSpan : StyleSpan(Typeface.ITALIC), RichMark { override val kind get() = RichKind.ITALIC }
internal class RichUnderlineSpan : UnderlineSpan(), RichMark { override val kind get() = RichKind.UNDERLINE }
internal class RichStrikeSpan : StrikethroughSpan(), RichMark { override val kind get() = RichKind.STRIKE }

internal class RichMonoSpan(override val kind: RichKind, private val style: ComposerStyle) : MetricAffectingSpan(), RichMark {
    override fun updateMeasureState(p: TextPaint) { p.typeface = style.monoTypeface }
    override fun updateDrawState(p: TextPaint) {
        p.typeface = style.monoTypeface
        p.bgColor = style.codeBackground
    }
}

/** Спойлер у автора — затенённый фон (текст виден, чтобы его можно было править). */
internal class RichSpoilerSpan(private val style: ComposerStyle) : CharacterStyle(), RichMark {
    override val kind get() = RichKind.SPOILER
    override fun updateDrawState(p: TextPaint) { p.bgColor = style.spoilerBackground }
}

internal class RichLinkSpan(override val url: String, private val style: ComposerStyle) : CharacterStyle(), RichMark {
    override val kind get() = RichKind.LINK
    override fun updateDrawState(p: TextPaint) {
        p.color = style.linkColor
        p.isUnderlineText = true
    }
}

internal class RichQuoteSpan(private val style: ComposerStyle) : LeadingMarginSpan, ParagraphStyle, RichMark {
    override val kind get() = RichKind.QUOTE
    override fun getLeadingMargin(first: Boolean) = style.quoteMarginPx
    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?
    ) {
        val saved = p.color
        val savedStyle = p.style
        p.color = style.quoteStripe
        p.style = Paint.Style.FILL
        c.drawRect(x.toFloat(), top.toFloat(), (x + dir * style.quoteStripePx).toFloat(), bottom.toFloat(), p)
        p.color = saved
        p.style = savedStyle
    }
}

private fun markFor(s: RichSpan, style: ComposerStyle): Any = when (s.kind) {
    RichKind.BOLD -> RichBoldSpan()
    RichKind.ITALIC -> RichItalicSpan()
    RichKind.UNDERLINE -> RichUnderlineSpan()
    RichKind.STRIKE -> RichStrikeSpan()
    RichKind.CODE, RichKind.PRE -> RichMonoSpan(s.kind, style)
    RichKind.SPOILER -> RichSpoilerSpan(style)
    RichKind.LINK -> RichLinkSpan(s.url.orEmpty(), style)
    RichKind.QUOTE -> RichQuoteSpan(style)
}

internal fun readRichSpans(text: Spanned): List<RichSpan> =
    text.getSpans(0, text.length, RichMark::class.java).mapNotNull { m ->
        val a = text.getSpanStart(m)
        val b = text.getSpanEnd(m)
        if (a < 0 || b <= a) null else RichSpan(a, b, m.kind, m.url)
    }

/** Заменить все наши span'ы на [spans] (span'ы IME, правописания и композиции не трогаем). */
internal fun writeRichSpans(text: Editable, spans: List<RichSpan>, style: ComposerStyle) {
    text.getSpans(0, text.length, RichMark::class.java).forEach { text.removeSpan(it) }
    for (s in spans) {
        val a = s.start.coerceIn(0, text.length)
        val b = s.end.coerceIn(a, text.length)
        if (b > a) text.setSpan(markFor(s, style), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

// ---------------- сам EditText ----------------

/** Пункты форматирования в меню выделения (⋮ системного меню, как в Telegram). null — «Обычный». */
internal data class FormatItem(val kind: RichKind?, val label: String)

@SuppressLint("ViewConstructor")
class RichEditText(context: Context) : EditText(context) {
    internal var style: ComposerStyle? = null
    internal var formatItems: List<FormatItem> = emptyList()
    internal var onFormat: ((RichKind?) -> Unit)? = null
    internal var onLinkRequest: ((Int, Int) -> Unit)? = null
    internal var onMedia: ((List<Uri>) -> Unit)? = null
    internal var onSelection: ((Int, Int) -> Unit)? = null

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        isVerticalScrollBarEnabled = true
        maxLines = 6
        minLines = 1
        // Многострочный ввод, заглавная в начале предложения, автокоррекция и подсказки клавиатуры.
        inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or
            EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES or EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN
        includeFontPadding = false
        customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                formatItems.forEachIndexed { i, item ->
                    menu.add(Menu.NONE, FORMAT_BASE + i, 1000 + i, item.label).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                }
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                val i = item.itemId - FORMAT_BASE
                val f = formatItems.getOrNull(i) ?: return false
                if (f.kind == RichKind.LINK) onLinkRequest?.invoke(selectionStart, selectionEnd) else onFormat?.invoke(f.kind)
                mode.finish()
                return true
            }
            override fun onDestroyActionMode(mode: ActionMode) {}
        }
    }

    fun applyStyle(s: ComposerStyle) {
        // update{} зовётся на каждой перерисовке — без изменений стиля ничего не трогаем.
        if (style == s) return
        style = s
        setTextColor(s.textColor)
        setHintTextColor(s.hintColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, s.textSizeSp)
        s.typeface?.let { typeface = it }
        highlightColor = s.selectionColor
        setPadding(0, s.paddingTopPx, 0, s.paddingBottomPx)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lineHeight = s.lineHeightPx
        } else {
            setLineSpacing((s.lineHeightPx - paint.fontMetricsInt.let { it.descent - it.ascent }).coerceAtLeast(0).toFloat(), 1f)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            textCursorDrawable = GradientDrawable().apply {
                setColor(s.cursorColor)
                setSize(s.cursorWidthPx, s.lineHeightPx)
            }
            textSelectHandle?.setTint(s.cursorColor)
            textSelectHandleLeft?.setTint(s.cursorColor)
            textSelectHandleRight?.setTint(s.cursorColor)
        }
        // Цвета span'ов зависят от темы — пересоздаём их при смене стиля.
        val e = text ?: return
        writeRichSpans(e, readRichSpans(e), s)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onSelection?.invoke(selStart, selEnd)
    }

    /** Картинки/GIF/стикеры с клавиатуры (commitContent) — как раньше через contentReceiver (#168). */
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs) ?: return null
        EditorInfoCompat.setContentMimeTypes(outAttrs, arrayOf("image/*", "video/*"))
        return InputConnectionCompat.createWrapper(ic, outAttrs) { info, flags, _ ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1 &&
                (flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) != 0
            ) {
                runCatching { info.requestPermission() }.onFailure { return@createWrapper false }
            }
            onMedia?.invoke(listOf(info.contentUri))
            true
        }
    }

    /** Вставка: медиа из буфера — в превью; текст — без чужих стилей (иначе виден стиль, а уйдёт без него). */
    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            val desc = cm.primaryClipDescription
            if (clip != null && desc != null && (desc.hasMimeType("image/*") || desc.hasMimeType("video/*"))) {
                val uris = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                if (uris.isNotEmpty()) {
                    onMedia?.invoke(uris)
                    return true
                }
            }
            return super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
        }
        return super.onTextContextMenuItem(id)
    }

    /** Хоткеи (#148): Ctrl+B/I/U, Ctrl+Shift+X/M/P, Ctrl+K. */
    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (!event.isCtrlPressed || selectionStart == selectionEnd) return super.onKeyShortcut(keyCode, event)
        val kind = when {
            keyCode == KeyEvent.KEYCODE_B && !event.isShiftPressed -> RichKind.BOLD
            keyCode == KeyEvent.KEYCODE_I && !event.isShiftPressed -> RichKind.ITALIC
            keyCode == KeyEvent.KEYCODE_U && !event.isShiftPressed -> RichKind.UNDERLINE
            keyCode == KeyEvent.KEYCODE_X && event.isShiftPressed -> RichKind.STRIKE
            keyCode == KeyEvent.KEYCODE_M && event.isShiftPressed -> RichKind.CODE
            keyCode == KeyEvent.KEYCODE_P && event.isShiftPressed -> RichKind.SPOILER
            keyCode == KeyEvent.KEYCODE_K && !event.isShiftPressed -> RichKind.LINK
            else -> return super.onKeyShortcut(keyCode, event)
        }
        if (kind == RichKind.LINK) onLinkRequest?.invoke(selectionStart, selectionEnd) else onFormat?.invoke(kind)
        return true
    }

    private companion object {
        const val FORMAT_BASE = 0x5F00
    }
}

// ---------------- состояние для Compose ----------------

/** Правка содержимого поля (тот же набор, что был у TextFieldState.edit в ChatScreen). */
class RichEdit internal constructor(private val e: Editable, private var sel: TextRange) {
    val selection: TextRange get() = sel
    val length: Int get() = e.length
    fun replace(start: Int, end: Int, text: String) {
        val a = start.coerceIn(0, e.length)
        val b = end.coerceIn(a, e.length)
        e.replace(a, b, text)
        sel = TextRange(a + text.length)
    }
    fun append(text: String) = replace(e.length, e.length, text)
    fun placeCursorAtEnd() { sel = TextRange(e.length) }
    fun placeCursorBeforeCharAt(i: Int) { sel = TextRange(i.coerceIn(0, e.length)) }
    internal val result get() = sel
}

/**
 * Держатель поля ввода: видимый текст и выделение — Compose-состояние (для упоминаний,
 * подсказок стикеров, «печатает…»), [markdown] — то, что уходит на сервер.
 */
class RichComposerState {
    /** Видимый текст (без маркеров). */
    var text by mutableStateOf("")
        private set
    var selection by mutableStateOf(TextRange.Zero)
        private set
    /** Растёт при любой смене стилей — чтобы пересчитать [markdown]-зависимое (счётчик). */
    var version by mutableStateOf(0)
        private set
    /** Запрос ссылки на диапазон (меню выделения / Ctrl+K) — диалог рисует Compose. */
    var linkRequest by mutableStateOf<TextRange?>(null)

    private var view: RichEditText? = null
    // Пока EditText не создан (или уже уничтожен) — содержимое живёт здесь.
    private val buffer = android.text.SpannableStringBuilder()
    private var bufferSel = TextRange.Zero
    internal var style: ComposerStyle? = null

    private fun editable(): Editable = view?.text ?: buffer

    fun markdown(): String {
        val e = editable()
        return RichMarkdown.toMarkdown(e.toString(), readRichSpans(e))
    }

    fun edit(block: RichEdit.() -> Unit) {
        val e = editable()
        val ed = RichEdit(e, selection)
        ed.block()
        applySelection(ed.result)
        sync()
    }

    fun clearText() {
        editable().clear()
        applySelection(TextRange.Zero)
        sync()
    }

    /** Простой текст (из «Поделиться», приветствие) — без разбора разметки. */
    fun setTextAndPlaceCursorAtEnd(plain: String) {
        val e = editable()
        e.replace(0, e.length, plain)
        e.getSpans(0, e.length, RichMark::class.java).forEach { e.removeSpan(it) }
        applySelection(TextRange(e.length))
        sync()
    }

    /** Разметка (черновик, правка сообщения): маркеры превращаются в стили. */
    fun setMarkdown(md: String) {
        val (plain, spans) = RichMarkdown.fromMarkdown(md)
        val e = editable()
        e.replace(0, e.length, plain)
        style?.let { writeRichSpans(e, spans, it) } ?: pendingSpans.addAll(spans)
        applySelection(TextRange(e.length))
        sync()
    }

    /** Добавить разметку в конец (цитата #160) — со стилями. */
    fun appendMarkdown(md: String) {
        val (plain, spans) = RichMarkdown.fromMarkdown(md)
        val e = editable()
        val at = e.length
        e.append(plain)
        val all = readRichSpans(e) + spans.map { it.copy(start = it.start + at, end = it.end + at) }
        style?.let { writeRichSpans(e, all, it) } ?: pendingSpans.addAll(all)
        applySelection(TextRange(e.length))
        sync()
    }

    private val pendingSpans = ArrayList<RichSpan>()

    /** Применить/снять стиль на текущем выделении (меню выделения, хоткеи). */
    fun applyFormat(kind: RichKind?, url: String? = null, range: TextRange = selection) {
        val e = editable()
        val st = style ?: return
        val plain = e.toString()
        val a = range.min.coerceIn(0, plain.length)
        val b = range.max.coerceIn(a, plain.length)
        if (b <= a && kind != RichKind.QUOTE) return
        val current = readRichSpans(e)
        val next = if (kind == null) RichMarkdown.remove(current, a, b, null)
        else RichMarkdown.toggle(plain, current, a, b, kind, url)
        writeRichSpans(e, next, st)
        version++
    }

    fun requestFocusAndShowKeyboard() {
        val v = view ?: return
        v.requestFocus()
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        val v = view ?: return
        val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun applySelection(r: TextRange) {
        val v = view
        val len = editable().length
        val clamped = TextRange(r.start.coerceIn(0, len), r.end.coerceIn(0, len))
        if (v != null) v.setSelection(clamped.min, clamped.max) else bufferSel = clamped
        selection = clamped
    }

    private fun sync() {
        text = editable().toString()
        version++
    }

    internal fun attach(v: RichEditText, s: ComposerStyle) {
        style = s
        view = v
        v.applyStyle(s)
        // Содержимое из буфера (если правили до создания View) переезжает в EditText.
        val spans = readRichSpans(buffer) + pendingSpans
        pendingSpans.clear()
        v.setText(buffer.toString())
        v.text?.let { writeRichSpans(it, spans, s) }
        v.setSelection(bufferSel.min.coerceAtMost(v.length()), bufferSel.max.coerceAtMost(v.length()))
        v.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(e: Editable) {
                // Пусто — сбрасываем стили (иначе следующий ввод унаследует «висящие» span'ы).
                if (e.isEmpty()) e.getSpans(0, 0, RichMark::class.java).forEach { e.removeSpan(it) }
                text = e.toString()
                version++
            }
        })
        v.onSelection = { a, b -> selection = TextRange(a, b) }
        sync()
    }

    internal fun detach(v: RichEditText) {
        if (view !== v) return
        // Сохраняем содержимое со стилями — View может пересоздаться (поворот, переход).
        val e = v.text ?: return
        buffer.clear()
        buffer.append(e.toString())
        readRichSpans(e).forEach { s -> buffer.setSpan(markFor(s, style ?: return@forEach), s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        bufferSel = TextRange(v.selectionStart.coerceAtLeast(0), v.selectionEnd.coerceAtLeast(0))
        view = null
    }
}

/**
 * Поле ввода с предпросмотром стилей. [formatItems] — пункты меню выделения.
 */
@Composable
internal fun RichTextField(
    state: RichComposerState,
    hint: String,
    formatItems: List<FormatItem>,
    onFocusChanged: (Boolean) -> Unit,
    onMedia: (List<Uri>) -> Unit,
    modifier: Modifier = Modifier,
    style: ComposerStyle = rememberComposerStyle(),
    maxLines: Int = 6,
) {
    AndroidView(
        factory = { ctx ->
            RichEditText(ctx).also { v ->
                state.attach(v, style)
            }
        },
        update = { v ->
            v.hint = hint
            v.maxLines = maxLines
            v.formatItems = formatItems
            v.onFormat = { kind -> state.applyFormat(kind) }
            v.onLinkRequest = { a, b -> if (b > a) state.linkRequest = TextRange(a, b) }
            v.onMedia = onMedia
            v.setOnFocusChangeListener { _, has -> onFocusChanged(has) }
            v.applyStyle(style)
            state.style = style
        },
        onRelease = { v -> state.detach(v) },
        modifier = modifier
    )
}

/** Цвет из Compose в Int для span'ов (для сторонних вызовов). */
internal fun Color.argb(): Int = toArgb()
