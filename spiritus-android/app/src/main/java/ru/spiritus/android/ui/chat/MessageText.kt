package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import ru.spiritus.android.R
import ru.spiritus.android.core.CodeHighlight
import ru.spiritus.android.core.CollapseResult
import ru.spiritus.android.core.QuoteHighlight
import ru.spiritus.android.core.CodeTokenKind
import ru.spiritus.android.core.Hashtags
import ru.spiritus.android.core.StyleKind
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.collapseQuotes
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.ui.findMentionSpans
import ru.spiritus.android.ui.kit.Palette
import ru.spiritus.android.ui.kit.blend
import ru.spiritus.android.ui.kit.withAlpha

/**
 * Текст пузыря (перенос `MessageBodyText`, #253): стили разметки (#148), код с подсветкой (#161),
 * спойлеры, цитаты со сворачиванием длинных (#160), ссылки, #теги (#157) и @упоминания (#27).
 *
 * Тапы ловит [MessageTextTouch]: касание «по ссылке» обрабатывается, остальное отдаётся пузырю —
 * долгое нажатие (меню) и двойной тап (реакция) по обычному тексту продолжают работать.
 */
class MessageText(
    private val view: TextView,
    private val onOpenUser: (String) -> Unit,
    private val onHashtag: ((String) -> Unit)?,
) {
    private var body: String = ""
    private var participants: List<ParticipantResponse> = emptyList()
    private var expandedQuotes: Set<Int> = emptySet()
    private var revealed: Set<Int> = emptySet()
    private var key: String? = null
    /** #368: скрытые спойлеры текущего текста — мерцают, пока виден текст. */
    private val spoilerSpans = ArrayList<SpoilerSpan>()
    private var shimmer: android.animation.ValueAnimator? = null
    private var palette: Palette? = null
    private var onBubble: Int = 0

    /** Тапабельные области текущего текста: [start, end) → действие. */
    private val taps = ArrayList<Triple<Int, Int, () -> Unit>>()

    init {
        view.setOnTouchListener(MessageTextTouch { offset -> handleTap(offset) })
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = updateShimmer()
            override fun onViewDetachedFromWindow(v: View) { shimmer?.cancel(); shimmer = null }
        })
    }

    /** #368: [key] — id сообщения: открытые спойлеры помнятся при перерисовке и прокрутке (на время работы приложения). */
    fun set(
        body: String, participants: List<ParticipantResponse>, p: Palette, textColor: Int, key: String? = null,
        quoteText: String? = null, quoteOffset: Int? = null,
    ) {
        if (body != this.body || key != this.key) {
            expandedQuotes = emptySet()
            revealed = key?.let { SpoilerReveals.get(it) } ?: emptySet()
        }
        this.quoteText = quoteText
        this.quoteOffset = quoteOffset
        this.key = key
        this.body = body
        this.participants = participants
        this.palette = p
        this.onBubble = textColor
        render()
    }

    private fun reveal(sp: SpoilerSpan, start: Int) {
        revealed = revealed + start
        key?.let { SpoilerReveals.put(it, revealed) }
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280
            addUpdateListener { sp.reveal = it.animatedValue as Float; view.invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { render() }
            })
            start()
        }
    }

    /** Мерцание скрытых спойлеров — пока TextView на экране. */
    private fun updateShimmer() {
        val need = spoilerSpans.isNotEmpty()
        if (!need) { shimmer?.cancel(); shimmer = null; return }
        if (shimmer != null) return
        shimmer = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            addUpdateListener { a -> val f = a.animatedValue as Float; for (sp in spoilerSpans) sp.phase = f; view.invalidate() }
            start()
        }
    }

    /** #160: подсветка цитируемого фрагмента (пока задана — длинные цитаты не сворачиваем, чтобы индексы были полными). */
    private var quoteText: String? = null
    private var quoteOffset: Int? = null

    /**
     * #160: смещение [fragment], выделенного в показанном (возможно свёрнутом) тексте с позиции [shownStart],
     * в полном plain-тексте. Свёртка только укорачивает текст, поэтому полная позиция не меньше показанной.
     */
    fun fullOffset(fragment: String, shownStart: Int): Int? {
        val plain = TextStyles.parse(body).plain
        val i = plain.indexOf(fragment, shownStart.coerceIn(0, plain.length))
        return if (i >= 0) i else plain.indexOf(fragment).takeIf { it >= 0 }
    }

    private fun render() {
        val p = palette ?: return
        spoilerSpans.clear()
        val full = TextStyles.parse(body)
        val hl = if (quoteText != null) QuoteHighlight.find(full.plain, quoteText, quoteOffset) else null
        val collapse = if (quoteText != null) CollapseResult(full, emptyList()) else collapseQuotes(full, expandedQuotes)
        val parsed = collapse.parsed
        val mentions = findMentionSpans(parsed.plain, participants)
        val hashtags = if (onHashtag == null) emptyList() else Hashtags.find(
            parsed.plain,
            parsed.spans.filter { it.kind == StyleKind.CODE || it.kind == StyleKind.PRE || it.kind == StyleKind.LINK }.map { it.start until it.end },
        )
        // #53: ссылка-приглашение spiritus://join/<токен> в тексте кликабельна (вне code/pre/уже ссылок).
        val skip = parsed.spans.filter { it.kind == StyleKind.CODE || it.kind == StyleKind.PRE || it.kind == StyleKind.LINK }.map { it.start until it.end }
        val joins = JOIN_RE.findAll(parsed.plain).filter { m -> skip.none { m.range.first in it } }.toList()
        taps.clear()
        val emojiSize = (view.textSize * 1.2f).toInt() // #319: свои смайлики — размером с эмодзи
        shimmer?.cancel(); shimmer = null
        if (parsed.spans.isEmpty() && parsed.quotes.isEmpty() && mentions.isEmpty() && hashtags.isEmpty() && joins.isEmpty() && hl == null) {
            if (ru.spiritus.android.ui.CustomEmoji.has(parsed.plain)) {
                val sb = SpannableStringBuilder(parsed.plain)
                ru.spiritus.android.ui.CustomEmoji.apply(view, sb, emojiSize)
                view.text = sb
            } else view.text = parsed.plain
            return
        }
        val accent = if (onBubble == p.onBubbleOut) onBubble else p.link
        val soft = withAlpha(onBubble, 0.12f)
        val sb = SpannableStringBuilder(parsed.plain)
        fun span(what: Any, s: Int, e: Int) { if (e > s) sb.setSpan(what, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        parsed.quotes.forEach { q -> span(BackgroundColorSpan(soft), q.start, q.end) }
        if (hl != null) span(BackgroundColorSpan(withAlpha(p.accent, 0.35f)), hl.first, hl.last + 1)
        for (s in parsed.spans) when (s.kind) {
            StyleKind.BOLD -> span(StyleSpan(Typeface.BOLD), s.start, s.end)
            StyleKind.ITALIC -> span(StyleSpan(Typeface.ITALIC), s.start, s.end)
            StyleKind.UNDERLINE -> span(UnderlineSpan(), s.start, s.end)
            StyleKind.STRIKE -> span(StrikethroughSpan(), s.start, s.end)
            StyleKind.CODE, StyleKind.PRE -> {
                span(TypefaceSpan("monospace"), s.start, s.end)
                span(BackgroundColorSpan(soft), s.start, s.end)
                val code = parsed.plain.substring(s.start, s.end)
                taps += Triple(s.start, s.end) { copy(code) }
            }
            StyleKind.SPOILER -> if (s.start !in revealed) {
                // #368: скрытый текст мерцает; тап — плавно проявляется, состояние помнится по id сообщения
                val sp = SpoilerSpan(onBubble)
                spoilerSpans += sp
                span(sp, s.start, s.end)
                taps += Triple(s.start, s.end) { reveal(sp, s.start) }
            }
            StyleKind.LINK -> {
                span(ForegroundColorSpan(accent), s.start, s.end)
                span(UnderlineSpan(), s.start, s.end)
                val url = s.url
                if (url != null) taps += Triple(s.start, s.end) { openUrl(url) }
            }
        }
        // #161: подсветка блоков кода — язык автора или автодетект.
        val kw = blend(accent, onBubble, 0.2f)
        for (pre in parsed.spans.filter { it.kind == StyleKind.PRE }) {
            val code = parsed.plain.substring(pre.start, pre.end)
            val lang = CodeHighlight.resolveLanguage(pre.lang, code)
            for (t in CodeHighlight.tokenize(code, lang)) {
                val s = pre.start + t.start; val e = pre.start + t.end
                when (t.kind) {
                    CodeTokenKind.KEYWORD, CodeTokenKind.HEADING -> { span(ForegroundColorSpan(kw), s, e); span(StyleSpan(Typeface.BOLD), s, e) }
                    CodeTokenKind.STRING -> span(ForegroundColorSpan(blend(0xFF2E9E5B.toInt(), onBubble, 0.3f)), s, e)
                    CodeTokenKind.COMMENT -> { span(ForegroundColorSpan(withAlpha(onBubble, 0.6f)), s, e); span(StyleSpan(Typeface.ITALIC), s, e) }
                    CodeTokenKind.NUMBER -> span(ForegroundColorSpan(blend(0xFFB86B1F.toInt(), onBubble, 0.3f)), s, e)
                }
            }
        }
        for (j in joins) {
            span(ForegroundColorSpan(accent), j.range.first, j.range.last + 1)
            span(UnderlineSpan(), j.range.first, j.range.last + 1)
            val url = j.value
            taps += Triple(j.range.first, j.range.last + 1) { openUrl(url) }
        }
        for (h in hashtags) {
            span(ForegroundColorSpan(accent), h.start, h.end)
            taps += Triple(h.start, h.end) { onHashtag?.invoke(h.tag) }
        }
        for (m in mentions) {
            span(ForegroundColorSpan(accent), m.start, m.end)
            span(StyleSpan(Typeface.BOLD), m.start, m.end)
            taps += Triple(m.start, m.end) { onOpenUser(m.userId) }
        }
        // Тап по длинной цитате — свернуть/раскрыть.
        for (q in collapse.longQuotes) taps += Triple(q.start, q.end) {
            expandedQuotes = if (q.key in expandedQuotes) expandedQuotes - q.key else expandedQuotes + q.key
            render()
        }
        ru.spiritus.android.ui.CustomEmoji.apply(view, sb, emojiSize)
        view.text = sb
        updateShimmer()
    }

    private fun handleTap(offset: Int): Boolean {
        val hit = taps.firstOrNull { offset in it.first until it.second } ?: return false
        hit.third()
        return true
    }

    /** Есть ли тапабельный элемент под смещением (для решения, перехватывать ли касание). */
    fun hasTapAt(offset: Int): Boolean = taps.any { offset in it.first until it.second }

    private fun openUrl(url: String) {
        // #30: ссылка-приглашение открывается диалогом превью внутри приложения.
        val activity = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<ru.spiritus.android.MainActivity>().firstOrNull()
        val serverBase = activity?.let {
            androidx.lifecycle.ViewModelProvider(it)[ru.spiritus.android.ui.MainViewModel::class.java].currentServer.value?.apiUrl
        }
        val token = ru.spiritus.android.core.parseInviteToken(url, serverBase)
        if (token != null && activity != null) { activity.pendingJoinToken.value = token; return }
        // #692: ссылка на бота — открыть личный чат с карточкой «Начать».
        val bot = ru.spiritus.android.core.parseBotLink(url, serverBase)
        if (bot != null && activity != null) { activity.pendingBotLink.value = bot; return }
        runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun copy(text: String) {
        view.context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, text))
        Toast.makeText(view.context, view.context.getString(R.string.fmt_copied), Toast.LENGTH_SHORT).show()
    }

    private inner class MessageTextTouch(private val onTap: (Int) -> Boolean) : View.OnTouchListener {
        private var downOffset = -1
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val tv = v as TextView
            if (tv.isTextSelectable) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val off = offsetAt(tv, e)
                    downOffset = if (off >= 0 && hasTapAt(off)) off else -1
                    return downOffset >= 0
                }
                MotionEvent.ACTION_UP -> {
                    if (downOffset < 0) return false
                    val off = offsetAt(tv, e)
                    val handled = off >= 0 && onTap(off)
                    downOffset = -1
                    return handled
                }
                MotionEvent.ACTION_CANCEL -> downOffset = -1
            }
            return downOffset >= 0
        }

        private fun offsetAt(tv: TextView, e: MotionEvent): Int {
            val layout = tv.layout ?: return -1
            val x = e.x - tv.totalPaddingLeft + tv.scrollX
            val y = e.y - tv.totalPaddingTop + tv.scrollY
            val line = layout.getLineForVertical(y.toInt())
            if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return -1
            return layout.getOffsetForHorizontal(line, x)
        }
    }
}

/** #368: открытые спойлеры по id сообщения (на время работы приложения). */
object SpoilerReveals {
    private val map = object : LinkedHashMap<String, Set<Int>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Set<Int>>?) = size > 500
    }
    fun get(key: String): Set<Int> = map[key] ?: emptySet()
    fun put(key: String, value: Set<Int>) { map[key] = value }
}

/** #368: скрытый текст — фон мерцает ([phase] 0..1), при открытии ([reveal] 0..1) текст проявляется, фон гаснет. */
class SpoilerSpan(private val base: Int) : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
    var phase = 0f
    var reveal = 0f
    override fun updateDrawState(tp: android.text.TextPaint) {
        tp.color = withAlpha(tp.color, reveal)
        tp.bgColor = withAlpha(base, (1f - reveal) * (0.22f + 0.2f * phase))
    }
}

private val JOIN_RE = Regex("spiritus://join/[A-Za-z0-9_-]{8,128}")

