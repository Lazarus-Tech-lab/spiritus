package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Test

class HashtagsTest {
    @Test fun findsTags() {
        val t = "привет #работа и #idea_2, но не # и не a#b"
        assertEquals(listOf("#работа", "#idea_2"), Hashtags.find(t).map { it.tag })
    }

    @Test fun ignoresShortAndAnchors() {
        assertEquals(emptyList<String>(), Hashtags.find("#a &#39; x#tag").map { it.tag })
    }

    @Test fun respectsExcludedRanges() {
        val t = "#one `#two` #three"
        val code = t.indexOf("#two")..(t.indexOf("#two") + 3)
        assertEquals(listOf("#one", "#three"), Hashtags.find(t, listOf(code)).map { it.tag })
    }

    @Test fun positionsAreCorrect() {
        val t = "a #tag b"
        val s = Hashtags.find(t).single()
        assertEquals("#tag", t.substring(s.start, s.end))
    }
}
