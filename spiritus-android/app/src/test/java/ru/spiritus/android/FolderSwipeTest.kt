package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.ui.folderSwipeOrder
import ru.spiritus.android.ui.nextFolderKey

class FolderSwipeTest {
    private val order = folderSwipeOrder(listOf("a", "b"))

    @Test fun orderIncludesAllAndNone() = assertEquals(listOf(null, "a", "b", "none"), order)

    @Test fun noFoldersMeansNothingToSwipe() {
        val o = folderSwipeOrder(emptyList())
        assertEquals(null, nextFolderKey(o, null, +1))
        assertEquals(null, nextFolderKey(o, null, -1))
    }

    @Test fun movesForwardAndBack() {
        assertEquals("a", nextFolderKey(order, null, +1))
        assertEquals("b", nextFolderKey(order, "a", +1))
        assertEquals("a", nextFolderKey(order, "b", -1))
    }

    @Test fun stopsAtEdges() {
        assertEquals(null, nextFolderKey(order, null, -1))
        assertEquals("none", nextFolderKey(order, "none", +1))
    }

    @Test fun unknownCurrentStartsFromAll() = assertEquals("a", nextFolderKey(order, "missing", +1))
}
