package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import ru.spiritus.android.R
import ru.spiritus.android.core.CodeHighlight
import ru.spiritus.android.core.CodeTokenKind
import ru.spiritus.android.core.CollapseResult
import ru.spiritus.android.core.HashtagSpan
import ru.spiritus.android.core.Hashtags
import ru.spiritus.android.core.LruMemo
import ru.spiritus.android.core.ParsedText
import ru.spiritus.android.core.StyleKind
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.collapseQuotes
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.ui.MentionSpan
import ru.spiritus.android.ui.findMentionSpans
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.type
import ru.spiritus.android.ui.kit.withAlpha

/**
 * Текст сообщения: стили (#148), подсветка кода (#161), сворачиваемые цитаты (#160), спойлеры,
 * ссылки, упоминания (#27) и #теги (#157). Тап обрабатывается только на интерактивных участках —
 * остальное (долгое нажатие, двойной тап, свайп) достаётся строке сообщения.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class MessageTextView(context: Context, t: Type = Type.Bubble) : TextView(context) {
    var onUser: (String) -> Unit = {}
    var onHashtag: ((String) -> Unit)? = null
    /** Долгое нажатие на интерактивном участке — как на самом сообщении. */
    var onLong: () -> Unit = {}

    private var body = ""
    private var participants: List<ParticipantResponse> = emptyList()
    private var fg = 0
    private var link = 0
    private val revealed = HashSet<Int>()
    private var expanded: Set<Int> = emptySet()
    private lateinit var collapse: CollapseResult
    private var mentions: List<MentionSpan> = emptyList()
    private var tags: List<HashtagSpan> = emptyList()

    init {
        includeFontPadding = false
        type(t)
    }

    fun bind(body: String, participants: List<ParticipantResponse>, textColor: Int, linkColor: Int, selectable: Boolean) {
        if (body != this.body) { revealed.clear(); expanded = emptySet() }
        this.body = body
        this.participants = participants
        fg = textColor
        link = linkColor
        if (isTextSelectable != selectable) setTextIsSelectable(selectable)
        // setTextIsSelectable включает нажатия — без выделения они принадлежат строке.
        if (!selectable) { isClickable = false; isLongClickable = false; isFocusable = false }
        render()
    }

    private fun render() {
        collapse = collapseQuotes(parsedOf(body), expanded)
        val p = collapse.parsed
        mentions = findMentionSpans(p.plain, participants)
        tags = if (onHashtag == null) emptyList() else Hashtags.find(
            p.plain, p.spans.filter { it.kind == StyleKind.CODE || it.kind == StyleKind.PRE || it.kind == StyleKind.LINK }.map { it.start until it.end },
        )
        setTextColor(fg)
        text = if (p.spans.isEmpty() && p.quotes.isEmpty() && mentions.isEmpty() && tags.isEmpty()) p.plain else styled(p)
    }

    private fun styled(p: ParsedText): CharSequence = SpannableString(p.plain).apply {
        fun put(span: Any, a: Int, b: Int) { if (b > a && b <= length) setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        val soft = withAlpha(fg, 0.12f)
        for (q in p.quotes) put(QuoteBlockSpan(link, withAlpha(link, 0.10f), 3.dp, 10.dp), q.start, q.end)
        for (s in p.spans) when (s.kind) {
            StyleKind.BOLD -> put(StyleSpan(Typeface.BOLD), s.start, s.end)
            StyleKind.ITALIC -> put(StyleSpan(Typeface.ITALIC), s.start, s.end)
            StyleKind.UNDERLINE -> put(UnderlineSpan(), s.start, s.end)
            StyleKind.STRIKE -> put(StrikethroughSpan(), s.start, s.end)
            StyleKind.CODE -> { put(TypefaceSpan("monospace"), s.start, s.end); put(BackgroundColorSpan(soft), s.start, s.end) }
            StyleKind.PRE -> {
                put(TypefaceSpan("monospace"), s.start, s.end)
                put(BackgroundColorSpan(soft), s.start, s.end)
                val code = p.plain.substring(s.start, s.end)
                for (tk in CodeHighlight.tokenize(code, CodeHighlight.resolveLanguage(s.lang, code))) {
                    val a = s.start + tk.start
                    val b = s.start + tk.end
                    when (tk.kind) {
                        CodeTokenKind.KEYWORD, CodeTokenKind.HEADING -> { put(ForegroundColorSpan(link), a, b); put(StyleSpan(Typeface.BOLD), a, b) }
                        CodeTokenKind.STRING -> put(ForegroundColorSpan(ru.spiritus.android.ui.kit.blend(fg, Theme.palette.online, 0.6f)), a, b)
                        CodeTokenKind.COMMENT -> { put(ForegroundColorSpan(withAlpha(fg, 0.6f)), a, b); put(StyleSpan(Typeface.ITALIC), a, b) }
                        CodeTokenKind.NUMBER -> put(ForegroundColorSpan(ru.spiritus.android.ui.kit.blend(fg, Theme.palette.danger, 0.5f)), a, b)
                    }
                }
            }
            // Спойлер спрятан до тапа: прозрачный текст на подложке.
            StyleKind.SPOILER -> if (s.start !in revealed) {
                put(ForegroundColorSpan(Color.TRANSPARENT), s.start, s.end)
                put(BackgroundColorSpan(withAlpha(fg, 0.28f)), s.start, s.end)
            }
            StyleKind.LINK -> { put(ForegroundColorSpan(link), s.start, s.end); put(UnderlineSpan(), s.start, s.end) }
        }
        for (h in tags) put(ForegroundColorSpan(link), h.start, h.end)
        for (m in mentions) { put(ForegroundColorSpan(link), m.start, m.end); put(StyleSpan(Typeface.BOLD), m.start, m.end) }
    }

    /** Что сделает тап в позиции [o]; null — обычный текст. */
    private fun actionAt(o: Int): (() -> Unit)? {
        val p = collapse.parsed
        p.links.firstOrNull { o in it.start until it.end && it.url != null }?.let { l ->
            return { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
        p.spoilers.firstOrNull { o in it.start until it.end && it.start !in revealed }?.let { s -> return { revealed += s.start; render() } }
        p.spans.firstOrNull { (it.kind == StyleKind.CODE || it.kind == StyleKind.PRE) && o in it.start until it.end }?.let { c ->
            return {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, p.plain.substring(c.start, c.end)))
                Toast.makeText(context, R.string.fmt_copied, Toast.LENGTH_SHORT).show()
            }
        }
        tags.firstOrNull { o in it.start until it.end }?.let { h -> return { onHashtag?.invoke(h.tag) } }
        mentions.firstOrNull { o in it.start until it.end }?.let { m -> return { onUser(m.userId) } }
        collapse.longQuotes.firstOrNull { o in it.start until it.end }?.let { q ->
            return { expanded = if (q.key in expanded) expanded - q.key else expanded + q.key; render() }
        }
        return null
    }

    private var pending: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = Runnable { pending = null; onLong() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isTextSelectable) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pending = hitOffset(event.x, event.y)?.let { actionAt(it) } ?: return false
                downX = event.x; downY = event.y
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) drop()
            MotionEvent.ACTION_UP -> { val a = pending; drop(); a?.invoke() }
            MotionEvent.ACTION_CANCEL -> drop()
        }
        return true
    }

    private fun drop() { removeCallbacks(longPress); pending = null }

    /** Символ под точкой; null — правее конца строки или мимо текста. */
    private fun hitOffset(x: Float, y: Float): Int? {
        val l = layout ?: return null
        val ty = y - totalPaddingTop
        if (ty < 0 || ty > l.height) return null
        val line = l.getLineForVertical(ty.toInt())
        val tx = x - totalPaddingLeft
        if (tx < l.getLineLeft(line) || tx > l.getLineRight(line)) return null
        return getOffsetForPosition(x, y).coerceIn(0, (text.length - 1).coerceAtLeast(0))
    }

    companion object {
        private val parsed = LruMemo<String, ParsedText>(300)
        private fun parsedOf(body: String): ParsedText = parsed.getOrPut(body) { TextStyles.parse(body) }
    }
}

/** Блок цитаты: полоска слева и подложка на всю ширину строки. */
private class QuoteBlockSpan(private val stripe: Int, private val fill: Int, private val stripePx: Int, private val margin: Int) :
    android.text.style.LeadingMarginSpan, android.text.style.LineBackgroundSpan {
    override fun getLeadingMargin(first: Boolean) = margin

    override fun drawLeadingMargin(
        c: android.graphics.Canvas, p: android.graphics.Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence?, start: Int, end: Int, first: Boolean, layout: android.text.Layout?,
    ) {
        val old = p.color
        p.color = stripe
        c.drawRect(x.toFloat(), top.toFloat(), (x + dir * stripePx).toFloat(), bottom.toFloat(), p)
        p.color = old
    }

    override fun drawBackground(
        c: android.graphics.Canvas, p: android.graphics.Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, line: Int,
    ) {
        val old = p.color
        p.color = fill
        c.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), p)
        p.color = old
    }
}
