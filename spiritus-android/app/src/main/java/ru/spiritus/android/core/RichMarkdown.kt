package ru.spiritus.android.core

/**
 * Поле ввода с предпросмотром стилей (EditText + span'ы): модель «текст без маркеров + стили»
 * и преобразование в разметку [TextStyles] и обратно. Пользователь видит жирный жирным, а на
 * сервер уходит та же разметка, что и раньше (`**`, `__`, `<u>`, `~~`, `` ` ``, ```` ``` ````,
 * `||`, `[текст](url)`, `> `). Маркеры, набранные руками, — обычный текст:
 * [toMarkdown] экранирует их минимально (пары `** __ ~~ ||`, `` ` ``, `[`, `<u>`, `> ` в начале строки,
 * `\` перед символом набора), [fromMarkdown] снимает экранирование (#735).
 */
enum class RichKind { BOLD, ITALIC, UNDERLINE, STRIKE, CODE, PRE, SPOILER, LINK, QUOTE }

data class RichSpan(val start: Int, val end: Int, val kind: RichKind, val url: String? = null)

object RichMarkdown {
    private val INLINE_ORDER = listOf(RichKind.LINK, RichKind.SPOILER, RichKind.BOLD, RichKind.ITALIC, RichKind.UNDERLINE, RichKind.STRIKE)

    private fun open(s: RichSpan) = when (s.kind) {
        RichKind.BOLD -> "**"; RichKind.ITALIC -> "__"; RichKind.UNDERLINE -> "<u>"
        RichKind.STRIKE -> "~~"; RichKind.SPOILER -> "||"; RichKind.LINK -> "["
        else -> ""
    }

    private fun close(s: RichSpan) = when (s.kind) {
        RichKind.BOLD -> "**"; RichKind.ITALIC -> "__"; RichKind.UNDERLINE -> "</u>"
        RichKind.STRIKE -> "~~"; RichKind.SPOILER -> "||"; RichKind.LINK -> "](${s.url.orEmpty()})"
        else -> ""
    }

    /** Нужен ли `\` перед символом [i] обычного текста, чтобы парсер не принял его за разметку. */
    private fun needsEscape(p: String, i: Int): Boolean {
        val c = p[i]
        val next = p.getOrNull(i + 1)
        return when (c) {
            '*', '_', '~', '|' -> next == c || p.getOrNull(i - 1) == c
            '`', '[' -> true
            '<' -> p.startsWith("<u>", i) || p.startsWith("</u>", i)
            '>' -> i == 0 || p[i - 1] == '\n'
            '\\' -> next != null && next in TextStyles.ESCAPABLE
            else -> false
        }
    }

    /** Текст + стили → разметка. Стили через перевод строки режутся на строки (как читает парсер). */
    fun toMarkdown(plain: String, spans: List<RichSpan>): String {
        val valid = spans.filter { it.end > it.start && it.start >= 0 && it.end <= plain.length }
        val quotes = valid.filter { it.kind == RichKind.QUOTE }
        val blocks = valid.filter { it.kind == RichKind.PRE || it.kind == RichKind.CODE }
        val inline = valid.filter { it.kind in INLINE_ORDER && !(it.kind == RichKind.LINK && it.url.isNullOrBlank()) }
        val out = StringBuilder()
        val stack = ArrayList<RichSpan>()

        fun isQuotedLine(lineStart: Int): Boolean {
            var e = plain.indexOf('\n', lineStart).let { if (it < 0) plain.length else it }
            if (e == lineStart) e = lineStart + 1
            return quotes.any { it.start < e && it.end > lineStart }
        }
        fun closeAll() { for (k in stack.indices.reversed()) out.append(close(stack[k])); }
        fun reopen(at: Int) {
            val keep = stack.filter { it.end > at }
            stack.clear()
            for (sp in keep) {
                // маркер открывается только перед не-пробелом — иначе парсер оставит его текстом
                if (at < plain.length && !plain[at].isWhitespace()) { out.append(open(sp)); stack += sp }
            }
        }

        var i = 0
        if (plain.isNotEmpty() && isQuotedLine(0)) out.append("> ")
        while (i < plain.length) {
            // блок кода / инлайн-код: содержимое как есть, без вложенных стилей
            val block = blocks.firstOrNull { it.start == i }
            if (block != null) {
                closeAll()
                val body = plain.substring(block.start, block.end)
                if (block.kind == RichKind.PRE) out.append("```\n").append(body).append("\n```")
                else out.append('`').append(body.replace("`", "'")).append('`')
                val active = stack.toList()
                stack.clear(); stack.addAll(active)
                i = block.end
                reopen(i)
                continue
            }
            // закрыть закончившиеся (с переоткрытием тех, что выше по стеку)
            if (stack.any { it.end <= i }) {
                closeAll()
                val keep = stack.filter { it.end > i }
                stack.clear(); stack.addAll(keep)
                val reopenList = stack.toList(); stack.clear()
                for (sp in reopenList) { out.append(open(sp)); stack += sp }
            }
            val c = plain[i]
            if (c == '\n') {
                closeAll()
                out.append('\n')
                val keep = stack.toList()
                stack.clear(); stack.addAll(keep)
                i++
                if (i < plain.length && isQuotedLine(i)) out.append("> ")
                reopen(i)
                continue
            }
            // открыть начинающиеся здесь (длинные снаружи); на пробеле — отложить до текста
            if (!c.isWhitespace()) {
                val starting = inline.filter { it.start <= i && it.end > i && stack.none { s -> s === it } &&
                    (it.start == i || plain.substring(it.start, i).isBlank() || plain.substring(it.start, i).contains('\n')) }
                    .sortedWith(compareByDescending<RichSpan> { it.end }.thenBy { INLINE_ORDER.indexOf(it.kind) })
                for (sp in starting) { out.append(open(sp)); stack += sp }
            }
            if (needsEscape(plain, i)) out.append('\\')
            out.append(c)
            i++
        }
        closeAll()
        return out.toString()
    }

    /** Разметка → текст + стили (через тот же парсер, что рисует ленту). */
    fun fromMarkdown(md: String): Pair<String, List<RichSpan>> {
        val parsed = TextStyles.parse(md)
        val spans = parsed.spans.mapNotNull { s ->
            val kind = when (s.kind) {
                StyleKind.BOLD -> RichKind.BOLD; StyleKind.ITALIC -> RichKind.ITALIC
                StyleKind.UNDERLINE -> RichKind.UNDERLINE; StyleKind.STRIKE -> RichKind.STRIKE
                StyleKind.CODE -> RichKind.CODE; StyleKind.PRE -> RichKind.PRE
                StyleKind.SPOILER -> RichKind.SPOILER; StyleKind.LINK -> RichKind.LINK
            }
            // автоссылки (url == текст) — не стиль, а обычный текст
            if (kind == RichKind.LINK && s.url == parsed.plain.substring(s.start, s.end)) null
            else RichSpan(s.start, s.end, kind, s.url)
        } + parsed.quotes.map { q ->
            val end = if (q.end > q.start && parsed.plain.getOrNull(q.end - 1) == '\n') q.end - 1 else q.end
            RichSpan(q.start, end, RichKind.QUOTE)
        }
        return parsed.plain to merge(spans)
    }

    /** Соседние/перекрытые span'ы одного типа (и одной ссылки) — один span. */
    fun merge(spans: List<RichSpan>): List<RichSpan> {
        val out = ArrayList<RichSpan>()
        for (s in spans.sortedWith(compareBy<RichSpan> { it.kind }.thenBy { it.url }.thenBy { it.start })) {
            val last = out.lastOrNull()
            if (last != null && last.kind == s.kind && last.url == s.url && s.start <= last.end && s.kind != RichKind.QUOTE) {
                out[out.size - 1] = last.copy(end = maxOf(last.end, s.end))
            } else out += s
        }
        return out
    }

    /** Расширить [start, end) до целых строк (для цитаты). */
    fun lineRange(plain: String, start: Int, end: Int): Pair<Int, Int> {
        var a = start.coerceIn(0, plain.length)
        while (a > 0 && plain[a - 1] != '\n') a--
        var b = end.coerceIn(a, plain.length)
        if (b > a && plain[b - 1] == '\n') b--
        while (b < plain.length && plain[b] != '\n') b++
        return a to b
    }

    /** Убрать стиль [kind] (null — все) с диапазона; части span'ов вне диапазона остаются. */
    fun remove(spans: List<RichSpan>, start: Int, end: Int, kind: RichKind?): List<RichSpan> = spans.flatMap { s ->
        if ((kind != null && s.kind != kind) || s.end <= start || s.start >= end) listOf(s)
        else listOfNotNull(
            s.copy(end = start).takeIf { it.end > it.start },
            s.copy(start = end).takeIf { it.end > it.start }
        )
    }

    /**
     * Переключить стиль на выделении (как в Telegram): если [kind] уже покрывает весь диапазон —
     * снять, иначе применить (склеиваясь с соседними). Ссылку с новым адресом — заменить.
     */
    fun toggle(plain: String, spans: List<RichSpan>, start0: Int, end0: Int, kind: RichKind, url: String? = null): List<RichSpan> {
        val (start, end) = if (kind == RichKind.QUOTE) lineRange(plain, start0, end0) else start0 to end0
        if (end <= start) return spans
        val same = spans.filter { it.kind == kind }
        val covered = (start until end).all { i -> plain[i] == '\n' || same.any { i >= it.start && i < it.end } }
        if (covered && (kind != RichKind.LINK || url == null)) return remove(spans, start, end, kind)
        val base = remove(spans, start, end, kind)
        return merge(base + RichSpan(start, end, kind, url))
    }
}
