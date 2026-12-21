package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollAnchorTest {
    @Test
    fun roundTrip() {
        val a = ScrollAnchor("msg-123", 42)
        assertEquals(a, ScrollAnchor.decode(a.encode()))
    }

    @Test
    fun idWithSeparatorSurvives() {
        val a = ScrollAnchor("a|b", 0)
        assertEquals(a, ScrollAnchor.decode(a.encode()))
    }

    @Test
    fun brokenValuesAreNull() {
        assertNull(ScrollAnchor.decode(null))
        assertNull(ScrollAnchor.decode(""))
        assertNull(ScrollAnchor.decode("abc"))
        assertNull(ScrollAnchor.decode("x|id"))
        assertNull(ScrollAnchor.decode("5|"))
    }
}
