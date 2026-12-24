package ru.spiritus.android.ui.chat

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
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import ru.spiritus.android.core.RichKind
import ru.spiritus.android.core.RichMarkdown
import ru.spiritus.android.core.RichSpan
import ru.spiritus.android.ui.kit.Palette
import ru.spiritus.android.ui.kit.Reactive
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.withAlpha

/*
 * Поле ввода с предпросмотром стилей (#243, перенос на View #253): системный EditText со span'ами
 * без маркеров, меню выделения с форматированием, медиа с клавиатуры, вставка без чужих стилей,
 * хоткеи. На сервер уходит разметка ([RichInput.markdown]) — модель «текст + стили ↔ разметка» в core/RichMarkdown.
 */

/**
 * Всё оформление поля в одном месте — новые параметры визуала добавлять сюда и в [composerStyle],
 * а [RichEditText.applyStyle] и span'ы их подхватывают.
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


// ---------------- span'ы поля (свои классы — чтобы отличать от span'ов IME и вставки) ----------------

interface RichMark {
    val kind: RichKind
    val url: String? get() = null
}

class RichBoldSpan : StyleSpan(Typeface.BOLD), RichMark { override val kind get() = RichKind.BOLD }
class RichItalicSpan : StyleSpan(Typeface.ITALIC), RichMark { override val kind get() = RichKind.ITALIC }
class RichUnderlineSpan : UnderlineSpan(), RichMark { override val kind get() = RichKind.UNDERLINE }
class RichStrikeSpan : StrikethroughSpan(), RichMark { override val kind get() = RichKind.STRIKE }

class RichMonoSpan(override val kind: RichKind, private val style: ComposerStyle) : MetricAffectingSpan(), RichMark {
    override fun updateMeasureState(p: TextPaint) { p.typeface = style.monoTypeface }
    override fun updateDrawState(p: TextPaint) {
        p.typeface = style.monoTypeface
        p.bgColor = style.codeBackground
    }
}

/** Спойлер у автора — затенённый фон (текст виден, чтобы его можно было править). */
class RichSpoilerSpan(private val style: ComposerStyle) : CharacterStyle(), RichMark {
    override val kind get() = RichKind.SPOILER
    override fun updateDrawState(p: TextPaint) { p.bgColor = style.spoilerBackground }
}

class RichLinkSpan(override val url: String, private val style: ComposerStyle) : CharacterStyle(), RichMark {
    override val kind get() = RichKind.LINK
    override fun updateDrawState(p: TextPaint) {
        p.color = style.linkColor
        p.isUnderlineText = true
    }
}

class RichQuoteSpan(private val style: ComposerStyle) : LeadingMarginSpan, ParagraphStyle, RichMark {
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

fun readRichSpans(text: Spanned): List<RichSpan> =
    text.getSpans(0, text.length, RichMark::class.java).mapNotNull { m ->
        val a = text.getSpanStart(m)
        val b = text.getSpanEnd(m)
        if (a < 0 || b <= a) null else RichSpan(a, b, m.kind, m.url)
    }

/** Заменить все наши span'ы на [spans] (span'ы IME, правописания и композиции не трогаем). */
fun writeRichSpans(text: Editable, spans: List<RichSpan>, style: ComposerStyle) {
    text.getSpans(0, text.length, RichMark::class.java).forEach { text.removeSpan(it) }
    for (s in spans) {
        val a = s.start.coerceIn(0, text.length)
        val b = s.end.coerceIn(a, text.length)
        if (b > a) text.setSpan(markFor(s, style), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

// ---------------- сам EditText ----------------

/** Пункты форматирования в меню выделения (⋮ системного меню, как в Telegram). null — «Обычный». */
data class FormatItem(val kind: RichKind?, val label: String)

@SuppressLint("ViewConstructor")
class RichEditText(context: Context) : EditText(context) {
    var style: ComposerStyle? = null
    var formatItems: List<FormatItem> = emptyList()
    var onFormat: ((RichKind?) -> Unit)? = null
    var onLinkRequest: ((Int, Int) -> Unit)? = null
    var onMedia: ((List<Uri>) -> Unit)? = null
    var onSelection: ((Int, Int) -> Unit)? = null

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


/** Стиль поля из палитры (макет: 16 sp, цвета текста/подсказки темы, курсор — акцент). */
fun composerStyle(p: Palette = Theme.palette, scale: Float = Theme.textScale): ComposerStyle = ComposerStyle(
    textColor = p.text,
    hintColor = p.muted,
    cursorColor = p.accent,
    selectionColor = withAlpha(p.accent, 0.3f),
    textSizeSp = 16f * scale,
    lineHeightPx = (21 * scale).toInt().dp,
    paddingTopPx = 13.dp,
    paddingBottomPx = 13.dp,
    codeBackground = withAlpha(p.text, 0.10f),
    spoilerBackground = withAlpha(p.text, 0.22f),
    quoteStripe = p.accent,
    linkColor = p.link,
    quoteMarginPx = 12.dp,
    quoteStripePx = 3.dp,
    cursorWidthPx = 2.dp,
)

/** Правка содержимого поля (как TextFieldState.edit). */
class RichEdit(private val e: Editable, private var selStart: Int, private var selEnd: Int) {
    val selectionMin: Int get() = minOf(selStart, selEnd)
    val selectionMax: Int get() = maxOf(selStart, selEnd)
    val length: Int get() = e.length
    fun replace(start: Int, end: Int, text: String) {
        val a = start.coerceIn(0, e.length)
        val b = end.coerceIn(a, e.length)
        e.replace(a, b, text)
        selStart = a + text.length; selEnd = selStart
    }
    fun append(text: String) = replace(e.length, e.length, text)
    fun placeCursorAtEnd() { selStart = e.length; selEnd = selStart }
    fun placeCursorBeforeCharAt(i: Int) { selStart = i.coerceIn(0, e.length); selEnd = selStart }
    val result: Pair<Int, Int> get() = selStart to selEnd
}

/**
 * Поле ввода чата + наблюдаемое состояние: видимый текст и выделение (упоминания, подсказки
 * стикеров, «печатает…»), [markdown] — то, что уходит на сервер.
 */
class RichInput(context: Context) : Reactive() {
    val view = RichEditText(context)
    var text by state(""); private set
    var selectionStart by state(0); private set
    var selectionEnd by state(0); private set
    /** Растёт при любой смене стилей — пересчитать зависимое от разметки (счётчик длины). */
    var version by state(0); private set
    /** Запрос ссылки на диапазон (меню выделения / Ctrl+K). */
    var onLinkRequest: ((Int, Int) -> Unit)? = null

    private var style: ComposerStyle = composerStyle()

    init {
        view.applyStyle(style)
        view.onFormat = { kind -> applyFormat(kind) }
        view.onLinkRequest = { a, b -> if (b > a) onLinkRequest?.invoke(a, b) }
        view.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(e: Editable) {
                // Пусто — сбрасываем стили (иначе следующий ввод унаследует «висящие» span'ы).
                if (e.isEmpty()) e.getSpans(0, 0, RichMark::class.java).forEach { e.removeSpan(it) }
                fixCustomEmoji(e)
                text = e.toString()
                version++
            }
        })
        view.onSelection = { a, b -> selectionStart = a; selectionEnd = b }
    }

    /**
     * #319: свои смайлики в поле — токен под картинкой. Стёрли часть токена (Backspace) — убираем его целиком;
     * новые токены (вставка, черновик, правка) получают картинку.
     */
    private var fixingEmoji = false
    private fun fixCustomEmoji(e: Editable) {
        if (fixingEmoji) return
        fixingEmoji = true
        try {
            for (span in e.getSpans(0, e.length, ru.spiritus.android.ui.CustomEmojiSpan::class.java)) {
                val s = e.getSpanStart(span); val end = e.getSpanEnd(span)
                val ok = s >= 0 && end > s && ru.spiritus.android.ui.CustomEmoji.TOKEN.matches(e.subSequence(s, end))
                if (!ok) {
                    e.removeSpan(span)
                    if (s in 0 until end) e.delete(s, end)
                }
            }
            if (ru.spiritus.android.ui.CustomEmoji.has(e)) ru.spiritus.android.ui.CustomEmoji.apply(view, e, (view.textSize * 1.2f).toInt())
        } finally {
            fixingEmoji = false
        }
    }

    /** #319: заменить [count] символов перед курсором (эмодзи из подсказки) своим смайликом. */
    fun replaceBeforeCursorWithCustomEmoji(count: Int, emoji: String, packId: String, stickerId: String) {
        val e = editable()
        val end = view.selectionStart.coerceIn(0, e.length)
        val start = (end - count).coerceAtLeast(0)
        view.setSelection(start, end)
        insertCustomEmoji(emoji, packId, stickerId)
    }

    /** #461: заменить диапазон [start, end) текстом (эмодзи из подсказки); курсор — после вставки. */
    fun replaceRangeWithText(start: Int, end: Int, s: String) {
        val e = editable()
        val a = start.coerceIn(0, e.length); val b = end.coerceIn(a, e.length)
        e.replace(a, b, s)
        view.setSelection((a + s.length).coerceAtMost(e.length))
        sync()
    }

    /** #461: заменить диапазон своим смайликом (токен #319). */
    fun replaceRangeWithCustomEmoji(start: Int, end: Int, emoji: String, packId: String, stickerId: String) {
        val e = editable()
        val a = start.coerceIn(0, e.length); val b = end.coerceIn(a, e.length)
        view.setSelection(a, b)
        insertCustomEmoji(emoji, packId, stickerId)
    }

    /** #461: автозамена — диапазоны применяются с конца, чтобы не сбить смещения. */
    fun replaceRanges(ranges: List<Triple<Int, Int, String>>) {
        if (ranges.isEmpty()) return
        val e = editable()
        val cursor = view.selectionStart
        var shift = 0
        for ((a, b, s) in ranges.sortedByDescending { it.first }) {
            e.replace(a, b, s)
            if (cursor >= b) shift += s.length - (b - a)
        }
        view.setSelection((cursor + shift).coerceIn(0, e.length))
        sync()
    }

    /** #319: вставить свой смайлик в позицию курсора. */
    fun insertCustomEmoji(emoji: String, packId: String, stickerId: String) {
        val e = editable()
        val token = ru.spiritus.android.ui.CustomEmoji.token(emoji, packId, stickerId)
        val a = view.selectionStart.coerceIn(0, e.length); val b = view.selectionEnd.coerceIn(a, e.length)
        e.replace(a, b, token)
        view.setSelection((a + token.length).coerceAtMost(e.length))
        fixCustomEmoji(e)
        sync()
    }

    /** Перекрасить поле и span'ы под новую тему. */
    fun restyle() {
        style = composerStyle()
        view.applyStyle(style)
    }

    private fun editable(): Editable = view.text!!

    fun markdown(): String {
        val e = editable()
        return RichMarkdown.toMarkdown(e.toString(), readRichSpans(e))
    }

    fun edit(block: RichEdit.() -> Unit) {
        val ed = RichEdit(editable(), view.selectionStart.coerceAtLeast(0), view.selectionEnd.coerceAtLeast(0))
        ed.block()
        val (a, b) = ed.result
        view.setSelection(a.coerceIn(0, view.length()), b.coerceIn(0, view.length()))
        sync()
    }

    fun clear() { editable().clear(); sync() }

    /** Простой текст (из «Поделиться», приветствие) — без разбора разметки. */
    fun setPlain(plain: String) {
        val e = editable()
        e.replace(0, e.length, plain)
        e.getSpans(0, e.length, RichMark::class.java).forEach { e.removeSpan(it) }
        view.setSelection(e.length)
        sync()
    }

    /** Разметка (правка сообщения): маркеры превращаются в стили. */
    fun setMarkdown(md: String) {
        val (plain, spans) = RichMarkdown.fromMarkdown(md)
        val e = editable()
        e.replace(0, e.length, plain)
        writeRichSpans(e, spans, style)
        view.setSelection(e.length)
        sync()
    }

    /** Добавить разметку в конец (цитата #160) — со стилями. */
    fun appendMarkdown(md: String) {
        val (plain, spans) = RichMarkdown.fromMarkdown(md)
        val e = editable()
        val at = e.length
        e.append(plain)
        writeRichSpans(e, readRichSpans(e) + spans.map { it.copy(start = it.start + at, end = it.end + at) }, style)
        view.setSelection(e.length)
        sync()
    }

    /** Применить/снять стиль на выделении (меню выделения, хоткеи). */
    fun applyFormat(kind: RichKind?, url: String? = null, start: Int = view.selectionStart, end: Int = view.selectionEnd) {
        val e = editable()
        val plain = e.toString()
        val a = minOf(start, end).coerceIn(0, plain.length)
        val b = maxOf(start, end).coerceIn(a, plain.length)
        if (b <= a && kind != RichKind.QUOTE) return
        val current = readRichSpans(e)
        val next = if (kind == null) RichMarkdown.remove(current, a, b, null) else RichMarkdown.toggle(plain, current, a, b, kind, url)
        writeRichSpans(e, next, style)
        version++
    }

    fun focusAndShowKeyboard() {
        view.requestFocus()
        (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hideKeyboard() {
        (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun sync() { text = editable().toString(); version++ }
}
