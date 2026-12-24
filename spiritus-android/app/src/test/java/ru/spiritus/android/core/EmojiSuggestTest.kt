package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSuggestTest {
    private fun e(emoji: String, short: String, ru: String, kw: List<String> = emptyList()) =
        EmojiEntry(emoji, 0, short, ru, kw, null)

    private val dict = listOf(
        e("👍", "thumbs_up", "палец вверх", listOf("лайк", "like")),
        e("❤️", "red_heart", "красное сердце", listOf("сердце", "love")),
        e("🙂", "slightly_smiling_face", "улыбка", listOf("smile")),
        e("😊", "smiling_face", "улыбающееся лицо", listOf("smile")),
    )

    @Test fun triggerWordAtCursor() {
        val t = EmojiSuggest.triggerBeforeCursor("привет лайк", 11)!!
        assertEquals(7, t.start); assertEquals("лайк", t.word); assertEquals(TriggerKind.WORD, t.kind)
    }

    @Test fun triggerCursorInMiddle() {
        val t = EmojiSuggest.triggerBeforeCursor("лайк дальше", 4)!!
        assertEquals(0, t.start); assertEquals("лайк", t.word)
    }

    @Test fun triggerEmoticon() {
        assertEquals(TriggerKind.EMOTICON, EmojiSuggest.triggerBeforeCursor("a :)", 4)!!.kind)
    }

    @Test fun triggerColonNeedsTwoChars() {
        assertNull(EmojiSuggest.triggerBeforeCursor(":h", 2))
        val t = EmojiSuggest.triggerBeforeCursor("x :he", 5)!!
        assertEquals(TriggerKind.COLON, t.kind); assertEquals("he", t.query)
        assertEquals("heart", EmojiSuggest.triggerBeforeCursor(":heart:", 7)!!.query)
    }

    @Test fun triggerNullForMentionSpaceAndEmpty() {
        assertNull(EmojiSuggest.triggerBeforeCursor("@ivan", 5))
        assertNull(EmojiSuggest.triggerBeforeCursor("слово ", 6))
        assertNull(EmojiSuggest.triggerBeforeCursor("", 0))
        assertNull(EmojiSuggest.triggerBeforeCursor("а", 1))
    }

    private fun trig(s: String) = EmojiSuggest.triggerBeforeCursor(s, s.length)!!

    @Test fun recentsFirst() {
        val r = EmojiSuggest.rank(dict, trig("smile"), recents = listOf("😊"))
        assertEquals(EmojiSuggestion.Standard("😊"), r.first())
    }

    @Test fun exactBeforePartial() {
        val r = EmojiSuggest.rank(dict, trig("улыбка"))
        assertEquals(EmojiSuggestion.Standard("🙂"), r.first())
    }

    @Test fun customByNameFirstSecondaryLast() {
        val byName = CustomCandidate("p1", "s1", "like_cat", listOf("🐱"), emptyList())
        val primary = CustomCandidate("p1", "s2", "cat", listOf("👍"), emptyList())
        val secondary = CustomCandidate("p2", "s3", "dog", listOf("🐶", "👍"), emptyList())
        val r = EmojiSuggest.rank(dict, trig("лайк"), customs = listOf(secondary, primary))
        assertEquals(EmojiSuggestion.Custom(primary), r.first())
        assertEquals(EmojiSuggestion.Custom(secondary), r.last())
        assertTrue(r.contains(EmojiSuggestion.Standard("👍")))
        val r2 = EmojiSuggest.rank(dict, trig("like"), customs = listOf(byName))
        assertEquals(EmojiSuggestion.Custom(byName), r2.first())
    }

    @Test fun sameNameInDifferentPacksAllShown() {
        val a = CustomCandidate("p1", "s1", "party", listOf("🎉"), emptyList())
        val b = CustomCandidate("p2", "s2", "party", listOf("🎊"), emptyList())
        val r = EmojiSuggest.rank(dict, trig("party"), customs = listOf(a, b))
        assertEquals(listOf(EmojiSuggestion.Custom(a), EmojiSuggestion.Custom(b)), r)
    }

    @Test fun emoticonRanking() {
        val r = EmojiSuggest.rank(dict, trig(":)"))
        assertEquals(EmojiSuggestion.Standard("🙂"), r.first())
    }

    @Test fun autoReplaceTokens() {
        val text = "ok :) и :red_heart: ну :nope:"
        val r = EmojiSuggest.autoReplaceRanges(text, dict)
        assertEquals(listOf("🙂", "❤️"), r.map { it.third })
        assertEquals(3 to 5, r[0].first to r[0].second)
    }

    @Test fun autoReplaceOnlyAtCursorToken() {
        val text = ":) :) "
        val r = EmojiSuggest.autoReplaceRanges(text, dict, onlyEndingAt = 5)
        assertEquals(1, r.size); assertEquals(3, r[0].first)
    }

    // #498
    @Test fun spaceTypedOnlyOnInsert() {
        assertTrue(EmojiSuggest.isSpaceTyped(":)", ":) ", 3))
        assertTrue(!EmojiSuggest.isSpaceTyped(":) ", ":)", 2)) // Backspace
        assertTrue(!EmojiSuggest.isSpaceTyped("a :) ", "a :) ", 5)) // смена курсора
        assertTrue(!EmojiSuggest.isSpaceTyped("ab", "a b", 1)) // пробел не перед курсором-вставкой
        assertTrue(!EmojiSuggest.isSpaceTyped("", "a b", 3)) // вставка фрагмента
    }

    @Test fun refreshGateOneRequestPerTtl() {
        val g = RefreshGate(1000, 100)
        assertTrue(g.tryStart(1)); assertTrue(!g.tryStart(2)) // уже идёт
        g.done(5, true)
        assertTrue(g.hasData); assertTrue(!g.tryStart(500)); assertTrue(!g.tryStart(1004))
        assertTrue(g.tryStart(1006)); g.done(1010, false)
        assertTrue(!g.tryStart(1050)); assertTrue(g.hasData) // после ошибки кэш остаётся, повтор не сразу
        assertTrue(g.tryStart(1200))
    }

    @Test fun backOrder() {
        fun n(sel: Boolean = false, panel: Boolean = false, st: Boolean = false, sug: Boolean = false, ed: Boolean = false) =
            ChatBack.next(false, false, sel, panel, st, sug, ed)
        assertEquals(BackStep.STICKER_PANEL, n(panel = true, st = true, sug = true))
        assertEquals(BackStep.EMOJI_SUGGEST, n(panel = true, sug = true))
        assertEquals(BackStep.PANEL, n(panel = true, ed = true))
        assertEquals(BackStep.STICKER_PANEL, n(st = true, sug = true, ed = true))
        assertEquals(BackStep.EMOJI_SUGGEST, n(sug = true, ed = true))
        assertEquals(BackStep.EDITING, n(ed = true))
        assertEquals(BackStep.NONE, n())
        assertEquals(BackStep.VIDEO, ChatBack.next(true, true, true, true, true, true, true))
    }
}
