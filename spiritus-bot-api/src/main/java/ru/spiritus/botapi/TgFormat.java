package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

/**
 * #696: форматирование Telegram (parse_mode HTML/MarkdownV2/Markdown или entities) -> RichMarkdown Spiritus
 * ({@code **} жирный, {@code __} курсив, {@code <u>} подчёркнутый, {@code ~~} зачёркнутый, {@code ||} спойлер,
 * {@code `} код, {@code ```} блок кода, {@code [текст](url)}, {@code > } цитата). Разбор, который не удался,
 * не даёт ошибки: уходит исходный текст как есть (см. {@link #format}).
 */
final class TgFormat {
    private TgFormat() {}

    static final String BOLD = "bold", ITALIC = "italic", UNDERLINE = "underline", STRIKE = "strikethrough",
            SPOILER = "spoiler", CODE = "code", PRE = "pre", LINK = "text_link", QUOTE = "blockquote";

    private static final Set<String> KNOWN = Set.of(BOLD, ITALIC, UNDERLINE, STRIKE, SPOILER, CODE, PRE, LINK, QUOTE);

    /** Диапазон [start, end) в UTF-16 единицах plain-текста (как offset/length у Telegram entities). */
    record Span(String type, int start, int end, String url, String language) {}

    record Parsed(String plain, List<Span> spans) {}

    /** rich — текст для Spiritus; plain + spans — для ответа Bot API (text и entities). */
    record Result(String rich, String plain, List<Span> spans) {}

    private static final class FormatException extends Exception {
        FormatException(String m) { super(m); }
    }

    /** Без parse_mode и entities текст уходит как есть (ручная разметка, как у людей). */
    static Result format(String text, String parseMode, JsonNode entities) {
        try {
            Parsed p;
            if (entities != null && entities.isArray() && !entities.isEmpty()) {
                p = fromEntities(text, entities);
            } else if (parseMode == null || parseMode.isBlank()) {
                return new Result(text, text, List.of());
            } else {
                p = switch (parseMode.trim().toLowerCase(Locale.ROOT)) {
                    case "html" -> html(text);
                    case "markdownv2" -> markdown(text, true);
                    case "markdown" -> markdown(text, false);
                    default -> throw new FormatException("unsupported parse mode");
                };
            }
            return new Result(toRich(p.plain(), p.spans()), p.plain(), p.spans());
        } catch (FormatException | RuntimeException e) {
            return new Result(text, text, List.of());
        }
    }

    // ---- entities ----

    static Parsed fromEntities(String text, JsonNode entities) throws FormatException {
        List<Span> spans = new ArrayList<>();
        for (JsonNode e : entities) {
            String type = e.path("type").asText("");
            if (!KNOWN.contains(type) && !type.equals("expandable_blockquote")) continue;
            if (type.equals("expandable_blockquote")) type = QUOTE;
            if (!e.path("offset").canConvertToInt() || !e.path("length").canConvertToInt()) throw new FormatException("bad entity");
            int start = e.get("offset").asInt();
            int end = start + e.get("length").asInt();
            if (start < 0 || end > text.length() || end <= start) throw new FormatException("entity out of range");
            String url = e.path("url").isTextual() ? e.get("url").asText() : null;
            if (type.equals(LINK) && (url == null || url.isBlank())) throw new FormatException("text_link without url");
            String lang = e.path("language").isTextual() ? e.get("language").asText() : null;
            spans.add(new Span(type, start, end, url, lang));
        }
        return new Parsed(text, spans);
    }

    // ---- HTML ----

    private static final class Open {
        final String tag;
        final String type;
        final int start;
        final String url;
        String language;

        Open(String tag, String type, int start, String url, String language) {
            this.tag = tag;
            this.type = type;
            this.start = start;
            this.url = url;
            this.language = language;
        }
    }

    static Parsed html(String s) throws FormatException {
        StringBuilder out = new StringBuilder();
        List<Span> spans = new ArrayList<>();
        Deque<Open> stack = new ArrayDeque<>();
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '<') {
                int j = s.indexOf('>', i);
                if (j < 0) throw new FormatException("unclosed tag");
                String tag = s.substring(i + 1, j).trim();
                if (tag.startsWith("/")) {
                    String name = tag.substring(1).trim().toLowerCase(Locale.ROOT);
                    Open o = stack.pollFirst();
                    if (o == null || !o.tag.equals(name)) throw new FormatException("mismatched tag");
                    if (o.type != null && out.length() > o.start) {
                        spans.add(new Span(o.type, o.start, out.length(), o.url, o.language));
                    }
                } else {
                    stack.addFirst(openTag(tag, out.length(), stack.peekFirst()));
                }
                i = j + 1;
            } else if (c == '&') {
                int j = s.indexOf(';', i);
                String decoded = j > i && j - i <= 10 ? entity(s.substring(i + 1, j)) : null;
                if (decoded != null) {
                    out.append(decoded);
                    i = j + 1;
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        if (!stack.isEmpty()) throw new FormatException("unclosed tag");
        return new Parsed(out.toString(), spans);
    }

    private static Open openTag(String tag, int pos, Open parent) throws FormatException {
        int sp = 0;
        while (sp < tag.length() && !Character.isWhitespace(tag.charAt(sp))) sp++;
        String name = tag.substring(0, sp).toLowerCase(Locale.ROOT);
        String attrs = tag.substring(sp);
        return switch (name) {
            case "b", "strong" -> new Open(name, BOLD, pos, null, null);
            case "i", "em" -> new Open(name, ITALIC, pos, null, null);
            case "u", "ins" -> new Open(name, UNDERLINE, pos, null, null);
            case "s", "strike", "del" -> new Open(name, STRIKE, pos, null, null);
            case "tg-spoiler" -> new Open(name, SPOILER, pos, null, null);
            case "blockquote" -> new Open(name, QUOTE, pos, null, null);
            case "tg-emoji" -> new Open(name, null, pos, null, null);
            case "span" -> {
                if (!"tg-spoiler".equals(attr(attrs, "class"))) throw new FormatException("unsupported span");
                yield new Open(name, SPOILER, pos, null, null);
            }
            case "a" -> {
                String href = attr(attrs, "href");
                if (href == null || href.isBlank()) throw new FormatException("a without href");
                yield new Open(name, LINK, pos, href, null);
            }
            case "pre" -> new Open(name, PRE, pos, null, null);
            case "code" -> {
                String cls = attr(attrs, "class");
                String lang = cls != null && cls.startsWith("language-") ? cls.substring(9) : null;
                if (parent != null && parent.tag.equals("pre") && parent.start == pos) {
                    if (lang != null) parent.language = lang; // <pre><code class="language-x"> — язык блока
                    yield new Open(name, null, pos, null, null);
                }
                yield new Open(name, CODE, pos, null, null);
            }
            default -> throw new FormatException("unsupported tag " + name);
        };
    }

    private static String attr(String attrs, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(attrs);
        if (!m.find()) return null;
        String v = m.group(1) != null ? m.group(1) : m.group(2);
        return v.replace("&amp;", "&").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">");
    }

    private static String entity(String name) {
        switch (name) {
            case "lt": return "<";
            case "gt": return ">";
            case "amp": return "&";
            case "quot": return "\"";
            default:
        }
        try {
            if (name.startsWith("#x") || name.startsWith("#X")) return new String(Character.toChars(Integer.parseInt(name.substring(2), 16)));
            if (name.startsWith("#")) return new String(Character.toChars(Integer.parseInt(name.substring(1))));
        } catch (IllegalArgumentException ignored) {
            // не число — остаётся литералом
        }
        return null;
    }

    // ---- MarkdownV2 / Markdown ----

    private static final class MdOpen {
        final String type;
        final int start;

        MdOpen(String type, int start) {
            this.type = type;
            this.start = start;
        }
    }

    /** v2 == true — MarkdownV2 (вложенность, __, ~, ||, цитаты, экранирование любого знака), иначе устаревший Markdown. */
    static Parsed markdown(String s, boolean v2) throws FormatException {
        StringBuilder out = new StringBuilder();
        List<Span> spans = new ArrayList<>();
        Deque<MdOpen> stack = new ArrayDeque<>();
        int quoteStart = -1;
        String linkUrl;
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            boolean lineStart = i == 0 || s.charAt(i - 1) == '\n';
            if (c == '\\' && i + 1 < n && (v2 ? s.charAt(i + 1) < 127 && !Character.isLetterOrDigit(s.charAt(i + 1))
                    : "_*`[".indexOf(s.charAt(i + 1)) >= 0)) {
                out.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '\n' && quoteStart >= 0) {
                if (out.length() > quoteStart) spans.add(new Span(QUOTE, quoteStart, out.length(), null, null));
                quoteStart = -1;
            }
            if (s.startsWith("```", i)) {
                int end = closing(s, i + 3, "```");
                if (end < 0) throw new FormatException("unclosed pre");
                String content = unescapeCode(s.substring(i + 3, end));
                String lang = null;
                int nl = content.indexOf('\n');
                if (nl >= 0) {
                    String first = content.substring(0, nl).trim();
                    if (first.matches("[A-Za-z0-9_+#.-]{1,32}")) {
                        lang = first;
                        content = content.substring(nl + 1);
                    }
                }
                if (!content.isEmpty()) {
                    spans.add(new Span(PRE, out.length(), out.length() + content.length(), null, lang));
                    out.append(content);
                }
                i = end + 3;
                continue;
            }
            if (c == '`') {
                int end = closing(s, i + 1, "`");
                if (end < 0) throw new FormatException("unclosed code");
                String content = unescapeCode(s.substring(i + 1, end));
                if (!content.isEmpty()) {
                    spans.add(new Span(CODE, out.length(), out.length() + content.length(), null, null));
                    out.append(content);
                }
                i = end + 1;
                continue;
            }
            String type = null;
            int len = 1;
            if (c == '*') type = BOLD;
            else if (c == '_') {
                if (v2 && i + 1 < n && s.charAt(i + 1) == '_') { type = UNDERLINE; len = 2; } else type = ITALIC;
            } else if (v2 && c == '~') type = STRIKE;
            else if (v2 && c == '|' && i + 1 < n && s.charAt(i + 1) == '|') { type = SPOILER; len = 2; }
            if (type != null) {
                MdOpen top = stack.peekFirst();
                boolean open = false;
                for (MdOpen o : stack) if (o.type.equals(type)) open = true;
                if (!open) {
                    stack.addFirst(new MdOpen(type, out.length()));
                } else {
                    if (top == null || !top.type.equals(type)) throw new FormatException("bad nesting");
                    stack.pollFirst();
                    if (out.length() > top.start) spans.add(new Span(type, top.start, out.length(), null, null));
                }
                i += len;
                continue;
            }
            if (c == '[') {
                stack.addFirst(new MdOpen(LINK, out.length()));
                i++;
                continue;
            }
            if (c == ']' && stack.peekFirst() != null && stack.peekFirst().type.equals(LINK)) {
                if (i + 1 >= n || s.charAt(i + 1) != '(') throw new FormatException("link without url");
                StringBuilder url = new StringBuilder();
                int j = i + 2;
                while (j < n && s.charAt(j) != ')') {
                    if (s.charAt(j) == '\\' && j + 1 < n) j++;
                    url.append(s.charAt(j));
                    j++;
                }
                if (j >= n || url.toString().isBlank()) throw new FormatException("bad link");
                linkUrl = url.toString().trim();
                MdOpen o = stack.pollFirst();
                if (out.length() > o.start) spans.add(new Span(LINK, o.start, out.length(), linkUrl, null));
                i = j + 1;
                continue;
            }
            if (v2 && c == '>' && lineStart && quoteStart < 0) {
                quoteStart = out.length();
                i++;
                continue;
            }
            out.append(c);
            i++;
        }
        if (!stack.isEmpty()) throw new FormatException("unclosed entity");
        if (quoteStart >= 0 && out.length() > quoteStart) spans.add(new Span(QUOTE, quoteStart, out.length(), null, null));
        return new Parsed(out.toString(), spans);
    }

    /** Индекс закрывающего маркера (неэкранированного) или -1. */
    private static int closing(String s, int from, String marker) {
        for (int i = from; i < s.length(); i++) {
            if (s.charAt(i) == '\\') { i++; continue; }
            if (s.startsWith(marker, i)) return i;
        }
        return -1;
    }

    private static String unescapeCode(String s) {
        return s.replace("\\`", "`").replace("\\\\", "\\");
    }

    // ---- Span -> RichMarkdown ----

    /** Вставка маркера перед символом pos; close — закрытие (раньше открытий на той же позиции). */
    private record Mark(int pos, boolean close, int order, String text, int seq) {
        Mark(int pos, boolean close, int order, String text) { this(pos, close, order, text, 0); }
    }

    static String toRich(String plain, List<Span> input) {
        List<Span> spans = normalize(plain, input);
        if (spans.isEmpty()) return escape(plain, 0, plain.length(), spans, (char) 0);
        List<Mark> marks = new ArrayList<>();
        int idx = 0;
        for (Span sp : spans) {
            idx++;
            int from = marks.size();
            switch (sp.type()) {
                case PRE -> {
                    String lang = sp.language() == null ? "" : sp.language().replaceAll("[^A-Za-z0-9_+#.-]", "");
                    boolean lead = sp.start() > 0 && plain.charAt(sp.start() - 1) != '\n';
                    boolean endsNl = plain.charAt(sp.end() - 1) == '\n';
                    boolean trail = sp.end() < plain.length() && plain.charAt(sp.end()) != '\n';
                    marks.add(new Mark(sp.start(), false, -sp.end(), (lead ? "\n" : "") + "```" + lang + "\n"));
                    marks.add(new Mark(sp.end(), true, -sp.start(), (endsNl ? "" : "\n") + "```" + (trail ? "\n" : "")));
                }
                case CODE -> {
                    marks.add(new Mark(sp.start(), false, -sp.end(), "`"));
                    marks.add(new Mark(sp.end(), true, -sp.start(), "`"));
                }
                case QUOTE -> {
                    int p = sp.start();
                    while (p < sp.end()) {
                        marks.add(new Mark(p, false, Integer.MIN_VALUE, "> "));
                        int nl = plain.indexOf('\n', p);
                        if (nl < 0 || nl >= sp.end()) break;
                        p = nl + 1;
                    }
                }
                default -> {
                    String open = switch (sp.type()) {
                        case BOLD -> "**";
                        case ITALIC -> "__";
                        case UNDERLINE -> "<u>";
                        case STRIKE -> "~~";
                        case SPOILER -> "||";
                        default -> "[";
                    };
                    String close = switch (sp.type()) {
                        case BOLD -> "**";
                        case ITALIC -> "__";
                        case UNDERLINE -> "</u>";
                        case STRIKE -> "~~";
                        case SPOILER -> "||";
                        default -> "](" + sp.url().replace(" ", "%20").replace(")", "%29") + ")";
                    };
                    // стиль не пересекает перевод строки: режем по строкам и отступаем от пробелов по краям
                    int p = sp.start();
                    while (p < sp.end()) {
                        int nl = plain.indexOf('\n', p);
                        int e = nl < 0 || nl > sp.end() ? sp.end() : nl;
                        int a = p;
                        int b = e;
                        while (a < b && Character.isWhitespace(plain.charAt(a))) a++;
                        while (b > a && Character.isWhitespace(plain.charAt(b - 1))) b--;
                        if (b > a) {
                            marks.add(new Mark(a, false, -b, open));
                            marks.add(new Mark(b, true, -a, close));
                        }
                        p = e + 1;
                    }
                }
            }
            for (int k = from; k < marks.size(); k++) {
                Mark m = marks.get(k);
                marks.set(k, new Mark(m.pos(), m.close(), m.order(), m.text(), idx));
            }
        }
        // на одной позиции: сначала закрытия (внутренние раньше), затем цитата, затем открытия (внешние раньше)
        marks.sort(Comparator.<Mark>comparingInt(Mark::pos)
                .thenComparing(m -> !m.close())
                .thenComparingInt(Mark::order)
                .thenComparingInt(m -> m.close() ? m.seq() : -m.seq()));
        TreeMap<Integer, StringBuilder> byPos = new TreeMap<>();
        for (Mark m : marks) byPos.computeIfAbsent(m.pos(), k -> new StringBuilder()).append(m.text());
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (var e : byPos.entrySet()) {
            int p = Math.min(e.getKey(), plain.length());
            StringBuilder mark = e.getValue();
            sb.append(escape(plain, last, p, spans, mark.length() == 0 ? (char) 0 : mark.charAt(0)));
            sb.append(mark);
            last = p;
        }
        sb.append(escape(plain, last, plain.length(), spans, (char) 0));
        return sb.toString();
    }

    /** Подмножество набора экранирования клиентов (TextStyles.ESCAPABLE), нужное для разметки. */
    private static final String ESCAPABLE = "\\*_~|`[]<>-";

    private static boolean inCodeAt(List<Span> spans, int pos) {
        for (Span sp : spans) {
            if ((sp.type().equals(CODE) || sp.type().equals(PRE)) && pos >= sp.start() && pos < sp.end()) return true;
        }
        return false;
    }

    private static boolean inInlineCodeAt(List<Span> spans, int pos) {
        for (Span sp : spans) {
            if (sp.type().equals(CODE) && pos >= sp.start() && pos < sp.end()) return true;
        }
        return false;
    }

    /**
     * Участок plain [from, to) для RichMarkdown: внутри inline-кода обратный апостроф заменяется на «'» (как в клиентах),
     * вне кода экранируется минимально, чтобы набранное текстом не стало разметкой (контракт #735): пары ** __ ~~ || --,
     * одиночный ` и [, <u>/</u>, "> " в начале строки и обратный слеш перед символом разметки.
     * next — первый символ вставки, идущей сразу за участком (для слеша на конце участка).
     */
    private static String escape(String plain, int from, int to, List<Span> spans, char next) {
        StringBuilder sb = new StringBuilder(to - from + 8);
        for (int i = from; i < to; i++) {
            char c = plain.charAt(i);
            if (inCodeAt(spans, i)) {
                sb.append(c == '`' && inInlineCodeAt(spans, i) ? '\'' : c);
                continue;
            }
            char nx = i + 1 < to ? plain.charAt(i + 1) : next;
            boolean esc = switch (c) {
                case '*', '_', '~', '|', '-' -> (i > 0 && plain.charAt(i - 1) == c && !inCodeAt(spans, i - 1))
                        || (i + 1 < plain.length() && plain.charAt(i + 1) == c && !inCodeAt(spans, i + 1));
                case '`', '[' -> true;
                case '<' -> plain.startsWith("<u>", i) || plain.startsWith("</u>", i);
                case '>' -> (i == 0 || plain.charAt(i - 1) == '\n') && i + 1 < plain.length() && plain.charAt(i + 1) == ' ';
                case '\\' -> nx != 0 && ESCAPABLE.indexOf(nx) >= 0;
                default -> false;
            };
            if (esc) sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    /** Граница внутри суррогатной пары сдвигается наружу; пересекающиеся диапазоны режутся и становятся вложенными. */
    private static List<Span> nest(String plain, List<Span> input) {
        List<Span> spans = new ArrayList<>();
        for (Span sp : input) {
            int a = sp.start();
            int b = sp.end();
            if (a > 0 && a < plain.length() && Character.isLowSurrogate(plain.charAt(a)) && Character.isHighSurrogate(plain.charAt(a - 1))) a--;
            if (b > 0 && b < plain.length() && Character.isLowSurrogate(plain.charAt(b)) && Character.isHighSurrogate(plain.charAt(b - 1))) b++;
            spans.add(new Span(sp.type(), a, b, sp.url(), sp.language()));
        }
        boolean changed = true;
        int guard = 0;
        while (changed && guard++ < 200) {
            changed = false;
            outer:
            for (int x = 0; x < spans.size(); x++) {
                for (int y = 0; y < spans.size(); y++) {
                    Span a = spans.get(x);
                    Span b = spans.get(y);
                    if (x == y || !(a.start() < b.start() && b.start() < a.end() && a.end() < b.end())) continue;
                    boolean bCode = b.type().equals(CODE) || b.type().equals(PRE);
                    boolean aCode = a.type().equals(CODE) || a.type().equals(PRE);
                    if (bCode && !aCode) {
                        spans.set(x, new Span(a.type(), a.start(), b.start(), a.url(), a.language()));
                        spans.add(new Span(a.type(), b.start(), a.end(), a.url(), a.language()));
                    } else {
                        spans.set(y, new Span(b.type(), b.start(), a.end(), b.url(), b.language()));
                        spans.add(new Span(b.type(), a.end(), b.end(), b.url(), b.language()));
                    }
                    changed = true;
                    break outer;
                }
            }
        }
        return spans;
    }

    /** Отбрасывает пустые диапазоны и стили внутри кода/блока кода (код не вкладывается). */
    private static List<Span> normalize(String plain, List<Span> input) {
        List<Span> out = new ArrayList<>();
        input = nest(plain, input);
        for (Span sp : input) {
            if (sp.end() <= sp.start() || sp.start() < 0 || sp.end() > plain.length()) continue;
            if (sp.type().equals(LINK) && sp.url() == null) continue;
            boolean insideCode = false;
            for (Span other : input) {
                if (other != sp && (other.type().equals(CODE) || other.type().equals(PRE))
                        && other.start() <= sp.start() && sp.end() <= other.end()
                        && !(other.start() == sp.start() && other.end() == sp.end() && other.type().equals(sp.type()))) {
                    insideCode = true;
                }
            }
            if (!insideCode) out.add(sp);
        }
        return out;
    }
}
