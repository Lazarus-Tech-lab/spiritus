package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.InlineResult

class InlineQueryTest {
    private fun r(id: String, type: String = "photo") = InlineResult(type = type, id = id)

    @Test fun trigger() {
        assertEquals(InlineTrigger("gif_bot", "cats"), parseInlineTrigger("@gif_bot cats"))
        assertEquals(InlineTrigger("gif_bot", ""), parseInlineTrigger("@gif_bot "))
        assertEquals(InlineTrigger("GifBot", "a b\nc"), parseInlineTrigger("@GifBot a b\nc"))
        assertNull(parseInlineTrigger("@gif_bot"))
        assertNull(parseInlineTrigger("@user hi"))
        assertNull(parseInlineTrigger("hi @gif_bot x"))
    }

    @Test fun filterAndMerge() {
        val a = filterInlineResults(listOf(r("1"), r("2", "video"), r("3", "article")))
        assertEquals(listOf("1", "3"), a.map { it.id })
        val p1 = tagInlineResults(listOf(r("a")), "q1")
        val all = appendInlineResults(p1, listOf(r("a"), r("b", "gif"), r("c", "weird")), "q2")
        assertEquals(listOf("a" to "q1", "b" to "q2"), all.map { it.result.id to it.queryId })
        assertEquals("@b_bot q", inlineText("b_bot", "q"))
        assertEquals("@b_bot q", inlineText("@b_bot", "q"))
    }

    @Test fun panelModes() {
        fun m(t: String, sel: Int = t.length, open: Boolean = false, inline: Boolean = true, cmds: Boolean = true, men: Boolean = true) =
            composerPanelMode(t, sel, open, inline, cmds, men)
        assertEquals(ComposerPanelMode.INLINE, m("@gif_bot x"))
        assertEquals(ComposerPanelMode.MENTION, m("@gif_bo"))
        assertEquals(ComposerPanelMode.MENTION, m("@anna"))
        assertEquals(ComposerPanelMode.NONE, m("@anna hi"))
        assertEquals(ComposerPanelMode.COMMAND, m("/st"))
        assertEquals(ComposerPanelMode.NONE, m("/st", cmds = false, men = false))
        assertEquals(ComposerPanelMode.NONE, m("@gif_bot x", open = true))
        assertEquals(ComposerPanelMode.NONE, m("@gif_bot x", inline = false, men = false))
        assertEquals(ComposerPanelMode.NONE, m("hello"))
    }
}
