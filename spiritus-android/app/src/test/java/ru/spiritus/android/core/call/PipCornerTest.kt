package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Test

class PipCornerTest {
    @Test fun nearestFourCorners() {
        assertEquals(Corner.TOP_LEFT, nearestCorner(10f, 10f, 100f, 200f))
        assertEquals(Corner.TOP_RIGHT, nearestCorner(90f, 10f, 100f, 200f))
        assertEquals(Corner.BOTTOM_LEFT, nearestCorner(10f, 190f, 100f, 200f))
        assertEquals(Corner.BOTTOM_RIGHT, nearestCorner(90f, 190f, 100f, 200f))
    }

    @Test fun centerAndBordersAreStable() {
        assertEquals(Corner.BOTTOM_RIGHT, nearestCorner(50f, 100f, 100f, 200f))
        assertEquals(Corner.TOP_LEFT, nearestCorner(-5f, -5f, 100f, 200f))
        assertEquals(Corner.BOTTOM_RIGHT, nearestCorner(500f, 900f, 100f, 200f))
    }

    @Test fun positionWithInsets() {
        val ins = PipInsets(left = 4, top = 30, right = 6, bottom = 100)
        assertEquals(PipPos(4 + 8, 30 + 8), cornerPosition(Corner.TOP_LEFT, 400, 800, 100, 150, ins, 8))
        assertEquals(PipPos(400 - 6 - 8 - 100, 30 + 8), cornerPosition(Corner.TOP_RIGHT, 400, 800, 100, 150, ins, 8))
        assertEquals(PipPos(12, 800 - 100 - 8 - 150), cornerPosition(Corner.BOTTOM_LEFT, 400, 800, 100, 150, ins, 8))
        assertEquals(PipPos(286, 542), cornerPosition(Corner.BOTTOM_RIGHT, 400, 800, 100, 150, ins, 8))
    }

    @Test fun parseCornerFallback() {
        assertEquals(Corner.TOP_LEFT, Corner.parse("TOP_LEFT"))
        assertEquals(Corner.BOTTOM_RIGHT, Corner.parse(null))
        assertEquals(Corner.BOTTOM_RIGHT, Corner.parse("x"))
    }
}
