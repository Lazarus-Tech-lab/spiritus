package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageGridLayoutTest {
    @Test fun smallCounts() {
        assertEquals(emptyList<Int>(), imageGridRows(0))
        assertEquals(listOf(1), imageGridRows(1))
        assertEquals(listOf(2), imageGridRows(2))
        assertEquals(listOf(1, 2), imageGridRows(3))
        assertEquals(listOf(2, 2), imageGridRows(4))
        assertEquals(listOf(2, 3), imageGridRows(5))
    }

    @Test fun largerCountsSumToCount() {
        for (n in 6..30) {
            val rows = imageGridRows(n)
            assertEquals("n=$n", n, rows.sum())
            assert(rows.all { it in 1..3 }) { "n=$n rows=$rows" }
        }
    }

    @Test fun sixAndNine() {
        assertEquals(listOf(3, 3), imageGridRows(6))
        assertEquals(listOf(2, 2, 3, 3), imageGridRows(10))
        assertEquals(listOf(3, 3, 3), imageGridRows(9))
    }
}
