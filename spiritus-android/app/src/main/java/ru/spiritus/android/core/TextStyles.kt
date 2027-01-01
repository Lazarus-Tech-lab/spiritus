package ru.spiritus.android.core

/**
 * #148 (A19): стили текста сообщений — разметка в духе Markdown + TDLib.
 *
 * Синтаксис (вставка из поля ввода — `ui/TextFormat.kt`):
 *  - `**жирный**`, `__курсив__`, `--подчёркнутый--` (или `<u>…</u>`), `~~зачёркнутый~~`,
 *  - экранирование (#159, #735): `\` + символ из набора `\ * _ ~ | ` [ ] < >` даёт этот символ буквально,
 *    обратный слеш пропадает; перед любым другим символом `\` остаётся текстом; внутри кода не действует,
 *  - `` `код` `` и блок кода ` ```lang … ``` ` (язык отбрасывается, подсветки пока нет),
 *  - `||спойлер||` — прячется до тапа,
 *  - `> цитата` в начале строки (соседние строки склеиваются в блок),
 *  - `[текст](url)` и автоссылки `http(s)://…`.
 *
 * Классический `@ник` разметкой не является — его подсветка отдельная (#27) и работает
 * по уже разобранному тексту. Индексы [StyleSpan] и [QuoteRange] — по [ParsedText.plain],
 * то есть по тексту без маркеров: так рендер не зависит от того, что пользователь написал.
 *
 * Незакрытый inline-маркер закрывается концом строки: одиночный `**` в середине фразы
 * не «съедает» остаток сообщения. Пара маркеров разного типа не закрывается —
 * (`**a __b**` останется текстом), это осознанное упрощение.
 */
enum class StyleKind { BOLD, ITALIC, UNDERLINE, STRIKE, CODE, PRE, SPOILER, LINK }

data class StyleSpan(
    val start: Int,
    val end: Int,
    val kind: StyleKind,
    /** Адрес для [StyleKind.LINK]. */
    val url: String? = null,
    /** Метка языка для [StyleKind.PRE] (```kotlin), как написал автор; null — не указан (#161). */
    val lang: String? = null
)

/** Диапазон строк-цитат в [ParsedText.plain]; завершающий `\n` строки включён. */
data class QuoteRange(val start: Int, val end: Int)

data class ParsedText(
    /** Текст без маркеров разметки — то, что показывают в пузыре. */
    val plain: String,
    val spans: List<StyleSpan>,
    val quotes: List<QuoteRange>
) {
    val spoilers: List<StyleSpan> get() = spans.filter { it.kind == StyleKind.SPOILER }
    val links: List<StyleSpan> get() = spans.filter { it.kind == StyleKind.LINK }
}

object TextStyles {

    /** Текст без разметки — для превью в списке чатов, ответа, поиска и уведомлений. */
    fun strip(src: String): String = parse(src).plain

    /**
     * #368: текст для превью (лента, цитата ответа, уведомление, закреп) — без разметки, а скрытый текст (спойлер)
     * заменён на «░» (не больше 6), чтобы превью его не выдавало.
     */
    fun preview(src: String): String {
        val p = parse(src)
        val sp = p.spoilers.sortedBy { it.start }
        if (sp.isEmpty()) return p.plain
        val out = StringBuilder()
        var at = 0
        for (s in sp) {
            if (s.start < at) continue
            out.append(p.plain, at, s.start)
            out.append("░".repeat((s.end - s.start).coerceIn(1, 6)))
            at = s.end
        }
        out.append(p.plain, at, p.plain.length)
        return out.toString()
    }

    fun parse(src0: String): ParsedText {
        val src = src0.replace("\r\n", "\n").replace('\r', '\n')
        val plain = StringBuilder()
        val spans = mutableListOf<StyleSpan>()
        val quotes = mutableListOf<QuoteRange>()
        val stack = ArrayDeque<StyleSpan>() // start — позиция в plain, kind — открытый стиль
        var quoteStart = -1
        var i = 0

        fun closeTop(kind: StyleKind): Boolean {
            val top = stack.lastOrNull() ?: return false
            if (top.kind != kind) return false
            stack.removeLast()
            if (plain.length > top.start) spans += StyleSpan(top.start, plain.length, kind)
            return true
        }

        fun closeAllInline() {
            while (stack.isNotEmpty()) {
                val top = stack.removeLast()
                if (plain.length > top.start) spans += StyleSpan(top.start, plain.length, top.kind)
            }
        }

        fun endQuoteLine() {
            if (quoteStart >= 0) {
                // Соседние цитат-строки склеиваются в один блок (разрыв — только пустой строкой).
                val last = quotes.lastOrNull()
                if (last != null && last.end == quoteStart) quotes[quotes.size - 1] = last.copy(end = plain.length)
                else quotes += QuoteRange(quoteStart, plain.length)
                quoteStart = -1
            }
        }

        fun lineStart(pos: Int) = pos == 0 || src[pos - 1] == '\n'

        while (i < src.length) {
            val c = src[i]

            if (c == '\n') {
                closeAllInline()
                plain.append('\n')
                endQuoteLine()
                i++
                continue
            }

            // Экранирование (#159): '\\' перед символом разметки оставляет его обычным текстом.
            if (c == '\\' && i + 1 < src.length && src[i + 1] in ESCAPABLE) {
                plain.append(src[i + 1])
                i += 2
                continue
            }

            // Цитата: '>' в начале строки (+ один пробел).
            if (lineStart(i) && c == '>') {
                if (quoteStart < 0) quoteStart = plain.length
                i++
                if (i < src.length && src[i] == ' ') i++
                continue
            }

            // Блок кода: ```…``` (перевод строки после языка отбрасывается).
            if (src.startsWith("```", i)) {
                endQuoteLine()
                closeAllInline()
                val close = src.indexOf("```", i + 3)
                val body = if (close < 0) src.substring(i + 3) else src.substring(i + 3, close)
                val nl = body.indexOf('\n')
                val hasLang = nl > 0 && looksLikeLang(body.substring(0, nl))
                // «```\nкод»: перевод строки сразу после ``` — не часть кода (иначе блок начинается пустой строкой).
                val content = when {
                    hasLang -> body.substring(nl + 1)
                    body.startsWith("\n") -> body.substring(1)
                    else -> body
                }
                val start = plain.length
                plain.append(content.trimEnd('\n'))
                if (plain.length > start) {
                    spans += StyleSpan(start, plain.length, StyleKind.PRE, lang = if (hasLang) body.substring(0, nl).trim() else null)
                }
                i = if (close < 0) src.length else close + 3
                continue
            }

            // Инлайн-код: `…` — до ближайшей второй обратной кавычки, без разбора маркеров.
            if (c == '`') {
                val close = src.indexOf('`', i + 1)
                if (close > i + 1) {
                    val start = plain.length
                    plain.append(src, i + 1, close)
                    spans += StyleSpan(start, plain.length, StyleKind.CODE)
                    i = close + 1
                    continue
                }
            }

            // <u>…</u> — единственный тег с отдельным закрытием; остальные маркеры — парные.
            if (src.startsWith("</u>", i)) {
                if (!closeTop(StyleKind.UNDERLINE)) plain.append("</u>")
                i += 4
                continue
            }
            val open = when {
                src.startsWith("**", i) -> StyleKind.BOLD to 2
                src.startsWith("__", i) -> StyleKind.ITALIC to 2
                src.startsWith("~~", i) -> StyleKind.STRIKE to 2
                src.startsWith("||", i) -> StyleKind.SPOILER to 2
                src.startsWith("<u>", i) -> StyleKind.UNDERLINE to 3
                src.startsWith("--", i) -> StyleKind.UNDERLINE to 2
                else -> null
            }
            if (open != null) {
                val (kind, len) = open
                val next = src.getOrNull(i + len)
                val isDash = src[i] == '-'
                when {
                    stack.lastOrNull()?.kind == kind -> closeTop(kind)
                    // «--»: открывается только перед буквой/цифрой и не после слова («a--b», «---», «->»).
                    isDash && !(next != null && next.isLetterOrDigit() && (i == 0 || !src[i - 1].isLetterOrDigit())) ->
                        plain.append(src, i, i + len)
                    // «цена ** 100»: маркер без слова после него — не открывается, остаётся текстом.
                    next == null || next.isWhitespace() -> plain.append(src, i, i + len)
                    else -> stack.addLast(StyleSpan(plain.length, plain.length, kind))
                }
                i += len
                continue
            }

            // Ссылка [текст](url).
            if (c == '[') {
                val closeBracket = src.indexOf(']', i + 1)
                if (closeBracket > i + 1 && src.startsWith("(", closeBracket + 1)) {
                    val closeParen = src.indexOf(')', closeBracket + 2)
                    val text = src.substring(i + 1, closeBracket)
                    if (closeParen > closeBracket + 2 && !text.contains('\n')) {
                        val url = src.substring(closeBracket + 2, closeParen).trim()
                        if (url.isNotEmpty()) {
                            val start = plain.length
                            plain.append(text)
                            spans += StyleSpan(start, plain.length, StyleKind.LINK, url)
                            i = closeParen + 1
                            continue
                        }
                    }
                }
            }

            // Автоссылка http://… / https://… (после буквы/цифры — не ссылка).
            if ((src.startsWith("http://", i) || src.startsWith("https://", i)) &&
                (i == 0 || !src[i - 1].isLetterOrDigit())
            ) {
                var j = i
                while (j < src.length && !src[j].isWhitespace() && src[j] !in "<>\"'") j++
                while (j > i && src[j - 1] in ".,;:!?") j--
                if (j > i + 7) {
                    val start = plain.length
                    plain.append(src, i, j)
                    spans += StyleSpan(start, plain.length, StyleKind.LINK, plain.substring(start))
                    i = j
                    continue
                }
            }

            plain.append(c)
            i++
        }

        endQuoteLine()
        closeAllInline()
        return ParsedText(plain.toString(), spans, quotes)
    }

    /** Символы, которые можно экранировать обратной косой чертой (#159). */
    const val ESCAPABLE = "\\*_~|`[]<>"

    /** Первая строка блока кода — метка языка (`kotlin`, `c++`), а не код. */
    private fun looksLikeLang(token: String): Boolean =
        token.length in 1..20 && token.all { it.isLetterOrDigit() || it in "+#_-" }
}
