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
import android.text.InputType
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
import android.widget.EditText
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import ru.spiritus.android.R
import ru.spiritus.android.core.RichKind
import ru.spiritus.android.core.RichMarkdown
import ru.spiritus.android.core.RichSpan
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.Palette
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.withAlpha

/*
 * #243: поле ввода на системном EditText — стили видны сразу (span'ы), служебных символов нет,
 * на сервер уходит разметка TextStyles. Правописание и откат автокоррекции — системные.
 */

/** Всё оформление поля в одном месте: новые параметры добавляются сюда и в [composerStyle]. */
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

/** Стиль поля из палитры темы. */
internal fun composerStyle(context: Context, p: Palette): ComposerStyle {
    val dm = context.resources.displayMetrics
    val size = Type.Body.sizeSp * Theme.textScale
    return ComposerStyle(
        textColor = p.text,
        hintColor = p.muted,
        cursorColor = p.accent,
        selectionColor = withAlpha(p.accent, 0.3f),
        textSizeSp = size,
        lineHeightPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size * 1.3f, dm).toInt(),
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
}

/** Пункты меню выделения; порядок — как в Telegram. */
private fun formatItems(c: Context): List<FormatItem> = listOf(
    FormatItem(RichKind.BOLD, c.getString(R.string.fmt_bold)),
    FormatItem(RichKind.ITALIC, c.getString(R.string.fmt_italic)),
    FormatItem(RichKind.UNDERLINE, c.getString(R.string.fmt_underline)),
    FormatItem(RichKind.STRIKE, c.getString(R.string.fmt_strike)),
    FormatItem(RichKind.CODE, c.getString(R.string.fmt_mono)),
    FormatItem(RichKind.PRE, c.getString(R.string.fmt_code)),
    FormatItem(RichKind.SPOILER, c.getString(R.string.fmt_spoiler)),
    FormatItem(RichKind.QUOTE, c.getString(R.string.fmt_quote)),
    FormatItem(RichKind.LINK, c.getString(R.string.fmt_link)),
    FormatItem(null, c.getString(R.string.fmt_clear)),
)

/** Диалог адреса ссылки для выделенного текста поля. */
fun RichEditText.askLinks(overlays: OverlayHost) {
    onLinkRequest = { a, b ->
        if (b > a) overlays.prompt(
            context, context.getString(R.string.fmt_link_title), "https://", context.getString(R.string.fmt_link_hint),
            context.getString(R.string.fmt_link_apply), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        ) { raw ->
            val url = raw.trim()
            if (url.isEmpty() || url == "https://") false
            else { applyFormat(RichKind.LINK, if ("://" in url || url.startsWith("mailto:")) url else "https://$url", a, b); true }
        }
    }
}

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

/** Пункты форматирования в меню выделения (⋮ системного меню, как в Telegram). null — «Обычный». */
internal data class FormatItem(val kind: RichKind?, val label: String)

/**
 * Поле ввода со стилями (#243): видимый текст без служебных символов, [markdown] — то, что уходит
 * на сервер. Вставка медиа с клавиатуры/из буфера — [onMedia]; любое изменение — [onEdited].
 */
@SuppressLint("ViewConstructor")
class RichEditText(context: Context) : EditText(context) {
    /** Текст или стили изменились. */
    var onEdited: (() -> Unit)? = null
    internal var style: ComposerStyle = composerStyle(context, Theme.palette)
    internal val formatItems: List<FormatItem> = formatItems(context)
    /** Запрос адреса ссылки для выделенного диапазона (меню выделения, Ctrl+K). */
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
                if (f.kind == RichKind.LINK) onLinkRequest?.invoke(selectionStart, selectionEnd) else applyFormat(f.kind)
                mode.finish()
                return true
            }
            override fun onDestroyActionMode(mode: ActionMode) {}
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(e: Editable) {
                // Пусто — сбрасываем стили (иначе следующий ввод унаследует «висящие» span'ы).
                if (e.isEmpty()) e.getSpans(0, 0, RichMark::class.java).forEach { e.removeSpan(it) }
                onEdited?.invoke()
            }
        })
        themed { p -> applyStyle(composerStyle(context, p)) }
    }

    fun applyStyle(s: ComposerStyle) {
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
        if (kind == RichKind.LINK) onLinkRequest?.invoke(selectionStart, selectionEnd) else applyFormat(kind)
        return true
    }

    val plain: String get() = text?.toString().orEmpty()

    /** Разметка [ru.spiritus.android.core.TextStyles] для отправки. */
    fun markdown(): String = text?.let { RichMarkdown.toMarkdown(it.toString(), readRichSpans(it)) }.orEmpty()

    fun clearText() { text?.clear() }

    /** Простой текст (из «Поделиться», приветствие) — без разбора разметки. */
    fun setPlain(s: String) {
        val e = text ?: return
        e.getSpans(0, e.length, RichMark::class.java).forEach { e.removeSpan(it) }
        e.replace(0, e.length, s)
        setSelection(e.length)
    }

    /** Разметка (правка сообщения, черновик): маркеры превращаются в стили. */
    fun setMarkdown(md: String) {
        val (plain, spans) = RichMarkdown.fromMarkdown(md)
        val e = text ?: return
        e.replace(0, e.length, plain)
        writeRichSpans(e, spans, style)
        setSelection(e.length)
        onEdited?.invoke()
    }

    /** Добавить разметку в конец (цитата #160) — со стилями. */
    fun appendMarkdown(md: String) {
        val (plain, spans) = RichMarkdown.fromMarkdown(md)
        val e = text ?: return
        val at = e.length
        val old = readRichSpans(e)
        e.append(plain)
        writeRichSpans(e, old + spans.map { it.copy(start = it.start + at, end = it.end + at) }, style)
        setSelection(e.length)
        onEdited?.invoke()
    }

    /** Вставить [s] вместо выделения (эмодзи). */
    fun insert(s: String) {
        val a = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
        val b = maxOf(selectionStart, selectionEnd).coerceAtLeast(a)
        replaceRange(a, b, s)
    }

    fun replaceRange(start: Int, end: Int, s: String) {
        val e = text ?: return
        val a = start.coerceIn(0, e.length)
        e.replace(a, end.coerceIn(a, e.length), s)
        setSelection((a + s.length).coerceAtMost(e.length))
    }

    /** Применить/снять стиль на выделении (меню выделения, хоткеи); null — «Обычный». */
    fun applyFormat(kind: RichKind?, url: String? = null, start: Int = selectionStart, end: Int = selectionEnd) {
        val e = text ?: return
        val plain = e.toString()
        val a = minOf(start, end).coerceIn(0, plain.length)
        val b = maxOf(start, end).coerceIn(a, plain.length)
        if (b <= a && kind != RichKind.QUOTE) return
        val current = readRichSpans(e)
        writeRichSpans(e, if (kind == null) RichMarkdown.remove(current, a, b, null) else RichMarkdown.toggle(plain, current, a, b, kind, url), style)
        onEdited?.invoke()
    }

    private companion object {
        const val FORMAT_BASE = 0x5F00
    }
}

