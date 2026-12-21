package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeHighlightTest {
    @Test fun normalizesAliases() {
        assertEquals("cpp", CodeHighlight.normalizeLang("C++"))
        assertEquals("csharp", CodeHighlight.normalizeLang("c#"))
        assertEquals("python", CodeHighlight.normalizeLang("py"))
        assertEquals("bash", CodeHighlight.normalizeLang("sh"))
        assertNull(CodeHighlight.normalizeLang("brainfuck"))
        assertNull(CodeHighlight.normalizeLang(null))
    }

    @Test fun detectsPython() {
        val code = "import os\n\ndef main():\n    print(os.getcwd())\n"
        assertEquals("python", CodeHighlight.detect(code))
    }

    @Test fun detectsJava() {
        val code = "public class Main {\n    public static void main(String[] args) {\n        System.out.println(\"hi\");\n    }\n}"
        assertEquals("java", CodeHighlight.detect(code))
    }

    @Test fun detectsCpp() {
        val code = "#include <iostream>\nint main() {\n    std::cout << 1;\n}"
        assertEquals("cpp", CodeHighlight.detect(code))
    }

    @Test fun detectsCsharp() {
        val code = "using System;\nclass A { static void Main() { Console.WriteLine(1); } }"
        assertEquals("csharp", CodeHighlight.detect(code))
    }

    @Test fun detectsBash() {
        val code = "#!/bin/bash\nsudo pacman -S git\necho \"ok\" && cd ~"
        assertEquals("bash", CodeHighlight.detect(code))
    }

    @Test fun detectsSqlAndJson() {
        assertEquals("sql", CodeHighlight.detect("SELECT id FROM users WHERE id = 1"))
        assertEquals("json", CodeHighlight.detect("{\"a\": 1, \"b\": [1, 2]}"))
    }

    @Test fun plainTextIsNotDetected() {
        assertNull(CodeHighlight.detect("просто текст без кода"))
        assertNull(CodeHighlight.detect(""))
    }

    @Test fun declaredLanguageWinsOverDetection() {
        assertEquals("python", CodeHighlight.resolveLanguage("python", "SELECT * FROM x"))
        assertEquals("sql", CodeHighlight.resolveLanguage(null, "SELECT * FROM x"))
        assertNull(CodeHighlight.resolveLanguage("unknownlang", "plain words"))
    }

    @Test fun tokenizesKeywordsStringsCommentsNumbers() {
        val code = "int x = 42; // note\nString s = \"a\";"
        val tokens = CodeHighlight.tokenize(code, "java")
        val kinds = tokens.map { code.substring(it.start, it.end) to it.kind }
        assertTrue(kinds.contains("int" to CodeTokenKind.KEYWORD))
        assertTrue(kinds.contains("42" to CodeTokenKind.NUMBER))
        assertTrue(kinds.contains("// note" to CodeTokenKind.COMMENT))
        assertTrue(kinds.contains("\"a\"" to CodeTokenKind.STRING))
    }

    @Test fun unknownLanguageHasNoTokens() = assertTrue(CodeHighlight.tokenize("x = 1", null).isEmpty())

    @Test fun markdownHeadings() {
        val code = "# Title\ntext **bold**"
        val tokens = CodeHighlight.tokenize(code, "markdown")
        assertTrue(tokens.any { it.kind == CodeTokenKind.HEADING && code.substring(it.start, it.end) == "# Title" })
        assertTrue(tokens.any { code.substring(it.start, it.end) == "**bold**" })
    }
}
