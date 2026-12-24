package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #462: слово/эмодзи → эмодзи → стикеры; порядок групп и фильтр «только мои паки». */
class StickerHintsTest {
    private val dict = EmojiSearch.parse(sequenceOf(
        "😊\t0\tsmiling_face\tулыбка\tулыбаться|smile\t",
        "👍\t0\tthumbs_up\tпалец вверх\tлайк|like\t",
    ))

    @Test fun oneWordOrOneEmojiOnly() {
        assertEquals("привет", StickerHints.query(" привет "))
        assertEquals("😀", StickerHints.query("😀"))
        assertNull(StickerHints.query("два слова"))
        assertNull(StickerHints.query("привет!"))
        assertNull(StickerHints.query("😀 😀"))
        assertNull(StickerHints.query("   "))
    }

    @Test fun wordBecomesEmojis() {
        assertEquals(listOf("👍"), StickerHints.emojisFor("лайк", dict))
        assertEquals(listOf("😊"), StickerHints.emojisFor("smile", dict))
        assertEquals(listOf("😀"), StickerHints.emojisFor("😀", dict))
        assertTrue(StickerHints.emojisFor("два слова", dict).isEmpty())
    }

    private val mine = HintSticker("p1", "a", listOf("👍"), true)
    private val mine2 = HintSticker("p1", "b", listOf("👍🏽"), true)
    private val fav = HintSticker("p2", "c", listOf("👍"), true)
    private val pub = HintSticker("p3", "d", listOf("👍"), false)
    private val other = HintSticker("p1", "e", listOf("🔥"), true)
    private val all = listOf(pub, mine, other, mine2, fav)

    @Test fun orderRecentsFavoritesInstalledPublic() {
        val r = StickerHints.select(all, listOf("👍"), recents = listOf("p1:b"), favorites = listOf("p2:c"), mineOnly = false)
        assertEquals(listOf("b", "c", "a", "d"), r.map { it.stickerId })
    }

    @Test fun mineOnlyDropsPublic() {
        val r = StickerHints.select(all, listOf("👍"), emptyList(), emptyList(), mineOnly = true)
        assertTrue(r.none { !it.installed })
        assertEquals(listOf("a", "b", "c"), r.map { it.stickerId })
    }

    @Test fun noEmojisNoStickers() {
        assertTrue(StickerHints.select(all, emptyList(), emptyList(), emptyList(), false).isEmpty())
    }
}
