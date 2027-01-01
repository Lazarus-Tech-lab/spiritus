package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #696: parse_mode/entities -> RichMarkdown. */
class TgFormatTest {
    static final ObjectMapper JSON = new ObjectMapper();

    private static TgFormat.Result f(String text, String mode) {
        return TgFormat.format(text, mode, null);
    }

    @Test
    void withoutParseModeTextIsUntouched() {
        TgFormat.Result r = f("**x** <b>y</b>", null);
        assertEquals("**x** <b>y</b>", r.rich());
        assertEquals("**x** <b>y</b>", r.plain());
        assertTrue(r.spans().isEmpty());
    }

    @Test
    void htmlBasicAndEscapes() {
        TgFormat.Result r = f("<b>bold</b> and <i>it</i> &lt;x&gt; &amp; <u>u</u> <s>s</s> <tg-spoiler>sp</tg-spoiler>", "HTML");
        assertEquals("**bold** and __it__ <x> & <u>u</u> ~~s~~ ||sp||", r.rich());
        assertEquals("bold and it <x> & u s sp", r.plain());
        assertEquals(5, r.spans().size());
    }

    @Test
    void htmlNestingLinkAndCode() {
        assertEquals("**__x__**", f("<b><i>x</i></b>", "html").rich());
        assertEquals("[t](http://e.com/a?b=1&c=2)", f("<a href=\"http://e.com/a?b=1&amp;c=2\">t</a>", "html").rich());
        assertEquals("a `x` b", f("a <code>x</code> b", "html").rich());
    }

    @Test
    void htmlPreWithLanguage() {
        TgFormat.Result r = f("<pre><code class=\"language-java\">int a;</code></pre>", "html");
        assertEquals("```java\nint a;\n```", r.rich());
        assertEquals("int a;", r.plain());
        assertEquals("pre", r.spans().get(0).type());
        assertEquals("java", r.spans().get(0).language());
    }

    @Test
    void brokenHtmlFallsBackToOriginal() {
        assertEquals("<b>oops", f("<b>oops", "HTML").rich());
        assertEquals("<b>a</i>", f("<b>a</i>", "HTML").plain());
        assertEquals("<div>x</div>", f("<div>x</div>", "HTML").rich());
        assertTrue(f("<b>oops", "HTML").spans().isEmpty());
    }

    @Test
    void markdownV2() {
        TgFormat.Result r = f("*bold* _it_ __under__ ~s~ ||sp|| `c` \\. \\*", "MarkdownV2");
        assertEquals("**bold** __it__ <u>under</u> ~~s~~ ||sp|| `c` . *", r.rich());
        assertEquals("bold it under s sp c . *", r.plain());
    }

    @Test
    void markdownV2LinkPreAndQuote() {
        assertEquals("[t](http://x.io)", f("[t](http://x.io)", "MarkdownV2").rich());
        assertEquals("```py\nx=1\n```", f("```py\nx=1\n```", "MarkdownV2").rich());
        TgFormat.Result q = f(">a\n>b\nc", "MarkdownV2");
        assertEquals("> a\n> b\nc", q.rich());
        assertEquals("a\nb\nc", q.plain());
    }

    @Test
    void markdownV2StyleDoesNotCrossNewline() {
        assertEquals("**a**\n**b**", f("*a\nb*", "MarkdownV2").rich());
    }

    @Test
    void markdownV2BadNestingOrUnclosedFallsBack() {
        assertEquals("*a _b* c_", f("*a _b* c_", "MarkdownV2").rich());
        assertEquals("*unclosed", f("*unclosed", "MarkdownV2").rich());
        assertEquals("snake_case", f("snake_case", "MarkdownV2").rich());
    }

    @Test
    void legacyMarkdown() {
        assertEquals("**b** __i__ [t](http://x) `c`", f("*b* _i_ [t](http://x) `c`", "Markdown").rich());
        assertEquals("a*b", f("a\\*b", "Markdown").plain());
        assertEquals("~x~", f("~x~", "Markdown").rich());
    }

    @Test
    void unknownParseModeIsPlain() {
        assertEquals("<b>x</b>", f("<b>x</b>", "Weird").rich());
    }

    @Test
    void entitiesUseUtf16Offsets() throws Exception {
        String text = "😀 hi there";
        var ents = JSON.readTree("[{\"type\":\"bold\",\"offset\":3,\"length\":2},"
                + "{\"type\":\"text_link\",\"offset\":6,\"length\":5,\"url\":\"http://a.b/c d\"},"
                + "{\"type\":\"mention\",\"offset\":0,\"length\":2}]");
        TgFormat.Result r = TgFormat.format(text, null, ents);
        assertEquals("😀 **hi** [there](http://a.b/c%20d)", r.rich());
        assertEquals(text, r.plain());
        assertEquals(2, r.spans().size());
        assertEquals(3, r.spans().get(0).start());
    }

    @Test
    void entitiesOutOfRangeFallBack() throws Exception {
        var ents = JSON.readTree("[{\"type\":\"bold\",\"offset\":2,\"length\":50}]");
        assertEquals("hey", TgFormat.format("hey", null, ents).rich());
    }

    @Test
    void entitiesCodeIgnoresInnerStylesAndBackticks() throws Exception {
        var ents = JSON.readTree("[{\"type\":\"code\",\"offset\":0,\"length\":5},{\"type\":\"bold\",\"offset\":1,\"length\":3}]");
        assertEquals("`a'b'c`", TgFormat.format("a`b`c", null, ents).rich());
    }

    @Test
    void entitiesPreAndNestedStyles() throws Exception {
        var ents = JSON.readTree("[{\"type\":\"bold\",\"offset\":0,\"length\":4},{\"type\":\"italic\",\"offset\":1,\"length\":2},"
                + "{\"type\":\"pre\",\"offset\":5,\"length\":3,\"language\":\"c\"}]");
        assertEquals("**a__bc__d**\n```c\nxyz\n```", TgFormat.format("abcd\nxyz", null, ents).rich()
                .replace("**a__bc__d** ", "**a__bc__d**"));
    }

    // ---- #735: экранирование и границы entities ----

    @Test
    void plainTextWithParseModeIsEscapedMinimally() {
        assertEquals("\\_\\_init\\_\\_", f("__init__", "HTML").rich());
        assertEquals("**a\\_\\_b**", f("<b>a__b</b>", "HTML").rich());
        assertEquals("snake_case and 2*3", f("snake_case and 2*3", "HTML").rich());
        assertEquals("\\*\\*x\\*\\* \\~\\~y\\~\\~ \\|\\|z\\|\\|", f("**x** ~~y~~ ||z||", "HTML").rich());
        assertEquals("\\`a \\[b]", f("`a [b]", "HTML").rich());
        assertEquals("< ok", f("&lt; ok", "HTML").rich());
        assertEquals("\\> q\nz", f("> q\nz", "HTML").rich());
        assertEquals("a > b", f("a > b", "HTML").rich());
        assertEquals("\\\\*x", f("\\*x", "HTML").rich());
        assertEquals("a\\b", f("a\\b", "HTML").rich());
        assertEquals("run \\-\\-help, a - b", f("run --help, a - b", "HTML").rich());
    }

    @Test
    void escapesDoNotApplyInsideCodeAndNoModeIsUntouched() {
        assertEquals("`a__b`", f("<code>a__b</code>", "HTML").rich());
        assertEquals("__init__", f("__init__", null).rich());
    }

    @Test
    void entitiesWithoutStylesStillEscape() throws Exception {
        var ents = JSON.readTree("[{\"type\":\"mention\",\"offset\":0,\"length\":2}]");
        assertEquals("\\_\\_init\\_\\_", TgFormat.format("__init__", null, ents).rich());
        var mention = JSON.readTree("[{\"type\":\"mention\",\"offset\":0,\"length\":1}]");
        assertEquals("\\<u>x\\</u>", TgFormat.format("<u>x</u>", null, mention).rich());
        var bold = JSON.readTree("[{\"type\":\"bold\",\"offset\":0,\"length\":1}]");
        assertEquals("**a**\\_\\_b", TgFormat.format("a__b", null, bold).rich());
    }

    @Test
    void entityBoundaryInsideSurrogatePairMovesOutwards() throws Exception {
        String text = "a😀b"; // a, emoji (2 units), b
        var ents = JSON.readTree("[{\"type\":\"bold\",\"offset\":2,\"length\":2}]"); // начало внутри пары: [2,4) -> [1,4)
        assertEquals("a**😀b**", TgFormat.format(text, null, ents).rich());
        var end = JSON.readTree("[{\"type\":\"bold\",\"offset\":0,\"length\":2}]"); // конец внутри пары: [0,2) -> [0,3)
        assertEquals("**a😀**b", TgFormat.format(text, null, end).rich());
    }

    @Test
    void partiallyOverlappingEntitiesBecomeNested() throws Exception {
        var ents = JSON.readTree("[{\"type\":\"bold\",\"offset\":0,\"length\":3},{\"type\":\"italic\",\"offset\":2,\"length\":3}]");
        assertEquals("**ab__c__**__de__", TgFormat.format("abcde", null, ents).rich());
    }
}
