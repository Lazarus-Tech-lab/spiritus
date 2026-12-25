package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SplitLayoutTest {
    @Test fun landscapeUsesLeftRightEdges() {
        assertEquals(SplitSide.FIRST, splitSideForDrop(30f, 400f, 1000f, 600f, true, 50f))
        assertEquals(SplitSide.SECOND, splitSideForDrop(970f, 100f, 1000f, 600f, true, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(500f, 10f, 1000f, 600f, true, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(500f, 590f, 1000f, 600f, true, 50f))
    }

    @Test fun portraitUsesTopBottomEdges() {
        assertEquals(SplitSide.FIRST, splitSideForDrop(300f, 30f, 600f, 1000f, true, 50f))
        assertEquals(SplitSide.SECOND, splitSideForDrop(100f, 970f, 600f, 1000f, true, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(10f, 500f, 600f, 1000f, true, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(590f, 500f, 600f, 1000f, true, 50f))
    }

    @Test fun cornerDropDoesNotSplit() {
        // Штатный угол: центр 66 px от края при пороге 50 px.
        assertEquals(SplitSide.NONE, splitSideForDrop(66f, 300f, 1600f, 900f, true, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(1534f, 300f, 1600f, 900f, true, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(300f, 66f, 900f, 1600f, true, 50f))
    }

    @Test fun reserveKeepsButtonsFree() {
        val r = splitRects(SplitSide.SECOND, 600, 1100, 100)!!
        assertEquals(SplitRect(0, 500, 600, 1000), r.thumb)
        assertEquals(SplitRect(0, 0, 600, 500), r.big)
        assertEquals(SplitRect(500, 0, 1000, 500), splitRects(SplitSide.SECOND, 1000, 600, 100)!!.thumb)
    }

    @Test fun phoneNeverSplits() {
        assertEquals(SplitSide.NONE, splitSideForDrop(1f, 1f, 1000f, 600f, false, 50f))
        assertEquals(SplitSide.NONE, splitSideForDrop(1f, 1f, 600f, 1000f, false, 50f))
    }

    @Test fun landscapeHalves() {
        val r = splitRects(SplitSide.FIRST, 1001, 600)!!
        assertEquals(SplitRect(0, 0, 500, 600), r.thumb)
        assertEquals(SplitRect(500, 0, 1001, 600), r.big)
        val s = splitRects(SplitSide.SECOND, 1000, 600)!!
        assertEquals(SplitRect(500, 0, 1000, 600), s.thumb)
        assertEquals(SplitRect(0, 0, 500, 600), s.big)
    }

    @Test fun portraitHalves() {
        val r = splitRects(SplitSide.FIRST, 600, 1000)!!
        assertEquals(SplitRect(0, 0, 600, 500), r.thumb)
        assertEquals(SplitRect(0, 500, 600, 1000), r.big)
        val s = splitRects(SplitSide.SECOND, 600, 1000)!!
        assertEquals(SplitRect(0, 500, 600, 1000), s.thumb)
    }

    @Test fun rotationKeepsSideAndSwapsAxis() {
        // FIRST: слева в горизонтали → сверху в вертикали.
        assertEquals(0, splitRects(SplitSide.FIRST, 1000, 600)!!.thumb.left)
        assertEquals(0, splitRects(SplitSide.FIRST, 600, 1000)!!.thumb.top)
        assertEquals(500, splitRects(SplitSide.FIRST, 600, 1000)!!.big.top)
    }

    @Test fun noneAndEmptyHaveNoLayout() {
        assertNull(splitRects(SplitSide.NONE, 1000, 600))
        assertNull(splitRects(SplitSide.FIRST, 0, 600))
    }

    @Test fun parseFallback() {
        assertEquals(SplitSide.SECOND, SplitSide.parse("SECOND"))
        assertEquals(SplitSide.NONE, SplitSide.parse(null))
        assertEquals(SplitSide.NONE, SplitSide.parse("x"))
    }
}
