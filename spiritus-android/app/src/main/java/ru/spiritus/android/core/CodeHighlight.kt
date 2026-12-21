package ru.spiritus.android.core

/**
 * #161: подсветка блоков кода ``` ```. Язык берётся из метки автора (```python) или
 * определяется по сигнатурам; если не распознан — подсветки нет (null).
 */
enum class CodeTokenKind { KEYWORD, STRING, COMMENT, NUMBER, HEADING }

data class CodeToken(val start: Int, val end: Int, val kind: CodeTokenKind)

object CodeHighlight {

    /** Метка языка автора → канонический id; null — язык неизвестен подсветке. */
    fun normalizeLang(raw: String?): String? {
        val l = raw?.trim()?.lowercase() ?: return null
        return when (l) {
            "java" -> "java"
            "kotlin", "kt", "kts" -> "kotlin"
            "c" -> "c"
            "c++", "cpp", "cc", "cxx", "hpp" -> "cpp"
            "c#", "cs", "csharp" -> "csharp"
            "python", "py", "python3" -> "python"
            "bash", "sh", "shell", "zsh", "console" -> "bash"
            "js", "javascript", "node", "ts", "typescript" -> "javascript"
            "sql" -> "sql"
            "json" -> "json"
            "md", "markdown" -> "markdown"
            else -> null
        }
    }

    /** Язык блока: указанный автором, иначе автодетект; null — не определён (без подсветки). */
    fun resolveLanguage(declared: String?, code: String): String? =
        normalizeLang(declared) ?: detect(code)

    private class Sig(val lang: String, val weight: Int, val re: Regex)

    private val sigs: List<Sig> = listOf(
        // Python
        Sig("python", 3, Regex("""(?m)^\s*def \w+\(.*\)\s*(->.*)?:\s*$""")),
        Sig("python", 2, Regex("""(?m)^\s*(from \S+ )?import \w""")),
        Sig("python", 2, Regex("""(?m)^\s*(elif|except|with .* as) .*:|\bself\.\w+""")),
        Sig("python", 1, Regex("""(?m)^\s*(if|for|while) .*:\s*$""")),
        Sig("python", 1, Regex("""\bprint\(""")),
        // Bash
        Sig("bash", 4, Regex("""^#!/(usr/)?bin/(env )?(ba|z)?sh""")),
        Sig("bash", 2, Regex("""(?m)^\s*(sudo|echo|cd|ls|grep|export|apt|apt-get|pacman|git|npm|chmod|cat|mkdir|rm|curl)\b""")),
        Sig("bash", 2, Regex("""\$\(|\$\{|\bthen\s*$|(?m)^\s*fi\s*$|\|\| |&& """)),
        // Java
        Sig("java", 3, Regex("""\bSystem\.out\.print""")),
        Sig("java", 3, Regex("""\bpublic\s+(static\s+)?(final\s+)?(class|interface|void|int|String)\b""")),
        Sig("java", 2, Regex("""@Override|\bimport java\.|String\[\]\s+args""")),
        // C#
        Sig("csharp", 3, Regex("""\bConsole\.Write(Line)?\(|\busing System|\bnamespace \w+""")),
        Sig("csharp", 2, Regex("""\{\s*get;\s*(set;)?\s*\}|\bstatic void Main\b""")),
        // C / C++
        Sig("cpp", 3, Regex("""#include\s*<\w+(\.h)?>""")),
        Sig("cpp", 3, Regex("""\bstd::|\bcout\s*<<|\bcin\s*>>|\bnullptr\b|\btemplate\s*<""")),
        Sig("cpp", 2, Regex("""\bint\s+main\s*\(""")),
        // Kotlin
        Sig("kotlin", 3, Regex("""\bfun\s+\w+\s*\(|\bdata class\b|\bval\s+\w+\s*[:=]|\bwhen\s*\(""")),
        Sig("kotlin", 1, Regex("""\bprintln\(""")),
        // JavaScript
        Sig("javascript", 3, Regex("""\bconsole\.log\(|\bfunction\s+\w*\s*\(|=>\s*[{(\w]""")),
        Sig("javascript", 2, Regex("""\b(const|let)\s+\w+\s*=""")),
        // SQL
        Sig("sql", 4, Regex("""(?is)\bselect\b.+\bfrom\b|\binsert\s+into\b|\bcreate\s+table\b|\bupdate\s+\w+\s+set\b""")),
        // JSON
        Sig("json", 4, Regex("""(?s)^\s*[\[{]\s*"[^"]*"\s*:""")),
        // Markdown
        Sig("markdown", 2, Regex("""(?m)^#{1,6}\s+\S""")),
        Sig("markdown", 1, Regex("""(?m)^\s*([-*]|\d+\.)\s+\S""")),
        Sig("markdown", 1, Regex("""\*\*[^*\n]+\*\*|\[[^\]\n]+]\([^)\n]+\)"""))
    )

    private val semicolonLineEnd = Regex("""(?m);\s*$""")

    /** Автодетект по сигнатурам; нужно набрать минимум 3 очка и обойти второго кандидата. */
    fun detect(code: String): String? {
        if (code.isBlank()) return null
        val scores = HashMap<String, Int>()
        for (sig in sigs) if (sig.re.containsMatchIn(code)) scores.merge(sig.lang, sig.weight, Int::plus)
        // Java/C# с «class»-ключевыми словами часто пересекаются с Kotlin/JS — штрафуем при «;» в конце строк.
        val semicolons = semicolonLineEnd.findAll(code).count()
        if (semicolons >= 2) {
            scores.computeIfPresent("python") { _, v -> v - 2 }
            scores.computeIfPresent("kotlin") { _, v -> v - 1 }
        }
        val sorted = scores.entries.sortedByDescending { it.value }
        val best = sorted.firstOrNull() ?: return null
        if (best.value < 3) return null
        val second = sorted.getOrNull(1)
        if (second != null && second.value == best.value) return null
        return best.key
    }

    private val cLikeKeywords = setOf(
        "if", "else", "for", "while", "do", "switch", "case", "break", "continue", "return",
        "class", "struct", "enum", "interface", "new", "this", "null", "true", "false", "void",
        "static", "final", "public", "private", "protected", "try", "catch", "finally", "throw", "throws",
        "import", "package", "extends", "implements", "int", "long", "double", "float", "char", "boolean", "byte", "short"
    )

    private val keywords: Map<String, Set<String>> = mapOf(
        "java" to cLikeKeywords + setOf("abstract", "instanceof", "synchronized", "volatile", "super", "default", "String"),
        "c" to cLikeKeywords + setOf("typedef", "sizeof", "unsigned", "signed", "const", "extern", "include", "define"),
        "cpp" to cLikeKeywords + setOf(
            "namespace", "using", "template", "typename", "nullptr", "virtual", "override", "auto", "const",
            "std", "include", "define", "bool", "operator", "delete"
        ),
        "csharp" to cLikeKeywords + setOf(
            "namespace", "using", "var", "string", "bool", "override", "virtual", "async", "await", "get", "set", "readonly", "sealed"
        ),
        "kotlin" to setOf(
            "fun", "val", "var", "if", "else", "for", "while", "when", "return", "class", "object", "interface",
            "data", "sealed", "enum", "import", "package", "null", "true", "false", "this", "super", "is", "in",
            "override", "private", "public", "internal", "suspend", "companion", "try", "catch", "finally", "throw"
        ),
        "python" to setOf(
            "def", "class", "if", "elif", "else", "for", "while", "return", "import", "from", "as", "with",
            "try", "except", "finally", "raise", "lambda", "pass", "break", "continue", "None", "True", "False",
            "and", "or", "not", "in", "is", "yield", "async", "await", "global", "self"
        ),
        "bash" to setOf(
            "if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case", "esac", "function",
            "in", "echo", "cd", "export", "sudo", "exit", "return", "local"
        ),
        "javascript" to setOf(
            "const", "let", "var", "function", "return", "if", "else", "for", "while", "switch", "case", "break",
            "continue", "class", "new", "this", "null", "undefined", "true", "false", "import", "export", "from",
            "async", "await", "try", "catch", "finally", "throw", "typeof", "interface", "type"
        ),
        "sql" to setOf(
            "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create", "table",
            "drop", "alter", "join", "left", "right", "inner", "outer", "on", "group", "by", "order", "having",
            "limit", "and", "or", "not", "null", "as", "distinct", "union", "primary", "key", "index"
        ),
        "json" to setOf("true", "false", "null")
    )

    private val numberRe = Regex("""\b\d+(\.\d+)?([eE][+-]?\d+)?\b""")

    /** Токены подсветки по тексту кода; пустой список — язык не поддержан. */
    fun tokenize(code: String, lang: String?): List<CodeToken> {
        if (lang == null) return emptyList()
        if (lang == "markdown") return tokenizeMarkdown(code)
        val kw = keywords[lang] ?: return emptyList()
        val caseInsensitive = lang == "sql"
        val lineComment: List<String> = when (lang) {
            "python", "bash" -> listOf("#")
            "sql" -> listOf("--")
            "json" -> emptyList()
            else -> listOf("//")
        }
        val blockComment = lang in setOf("java", "c", "cpp", "csharp", "kotlin", "javascript", "sql")
        val tokens = ArrayList<CodeToken>()
        var i = 0
        val n = code.length
        while (i < n) {
            val c = code[i]
            // Блочный комментарий.
            if (blockComment && code.startsWith("/*", i)) {
                val end = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                tokens += CodeToken(i, end, CodeTokenKind.COMMENT)
                i = end
                continue
            }
            // Строчный комментарий.
            val lc = lineComment.firstOrNull { code.startsWith(it, i) && !(it == "#" && lang == "bash" && code.startsWith("#!", i) && i == 0) }
            if (lc != null) {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                tokens += CodeToken(i, end, CodeTokenKind.COMMENT)
                i = end
                continue
            }
            // Строки.
            if (c == '"' || c == '\'' || (c == '`' && lang in setOf("javascript", "bash", "sql"))) {
                var j = i + 1
                while (j < n && code[j] != c && code[j] != '\n') {
                    if (code[j] == '\\' && j + 1 < n) j++
                    j++
                }
                val end = if (j < n && code[j] == c) j + 1 else j
                // Одиночная ' в тексте (апостроф) без пары на строке — не строка.
                if (end - i > 1 || c == '"') tokens += CodeToken(i, end, CodeTokenKind.STRING)
                i = maxOf(end, i + 1)
                continue
            }
            // Слова и числа.
            if (c.isLetter() || c == '_') {
                var j = i + 1
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                val word = code.substring(i, j)
                val key = if (caseInsensitive) word.lowercase() else word
                if (key in kw) tokens += CodeToken(i, j, CodeTokenKind.KEYWORD)
                i = j
                continue
            }
            if (c.isDigit()) {
                val m = numberRe.find(code, i)
                if (m != null && m.range.first == i) {
                    tokens += CodeToken(i, m.range.last + 1, CodeTokenKind.NUMBER)
                    i = m.range.last + 1
                    continue
                }
            }
            i++
        }
        return tokens
    }

    private fun tokenizeMarkdown(code: String): List<CodeToken> {
        val tokens = ArrayList<CodeToken>()
        var pos = 0
        for (line in code.split('\n')) {
            if (Regex("""^#{1,6}\s""").containsMatchIn(line)) {
                tokens += CodeToken(pos, pos + line.length, CodeTokenKind.HEADING)
            } else {
                Regex("""\*\*[^*\n]+\*\*|`[^`\n]+`""").findAll(line).forEach {
                    tokens += CodeToken(pos + it.range.first, pos + it.range.last + 1, CodeTokenKind.KEYWORD)
                }
            }
            pos += line.length + 1
        }
        return tokens
    }
}
