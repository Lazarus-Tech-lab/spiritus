package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.core.PhotoEditLogic.Corner
import ru.spiritus.android.core.PhotoEditLogic.NRect

class PhotoEditLogicTest {
    private fun eq(a: NRect, b: NRect) {
        assertEquals(a.left, b.left, 1e-4f); assertEquals(a.top, b.top, 1e-4f)
        assertEquals(a.right, b.right, 1e-4f); assertEquals(a.bottom, b.bottom, 1e-4f)
    }

    @Test fun dragClampsToImage() =
        eq(NRect(0f, 0f, 1f, 1f), PhotoEditLogic.dragCorner(PhotoEditLogic.FULL, Corner.TOP_LEFT, -0.5f, -0.5f))

    @Test fun dragKeepsMinSize() =
        eq(NRect(0.9f, 0f, 1f, 1f), PhotoEditLogic.dragCorner(PhotoEditLogic.FULL, Corner.TOP_LEFT, 2f, 0f))

    @Test fun moveStaysInside() =
        eq(NRect(0.5f, 0.5f, 1f, 1f), PhotoEditLogic.move(NRect(0.2f, 0.2f, 0.7f, 0.7f), 1f, 1f))

    @Test fun cornerHit() {
        assertEquals(Corner.BOTTOM_RIGHT, PhotoEditLogic.cornerAt(PhotoEditLogic.FULL, 0.97f, 0.98f, 0.05f))
        assertNull(PhotoEditLogic.cornerAt(PhotoEditLogic.FULL, 0.5f, 0.5f, 0.05f))
    }

    @Test fun fourRotationsIdentity() {
        val r = NRect(0.1f, 0.2f, 0.5f, 0.9f)
        var x = r
        repeat(4) { x = PhotoEditLogic.rotateRect(x) }
        eq(r, x)
    }

    @Test fun rotatedSizeSwaps() = assertEquals(300 to 400, PhotoEditLogic.rotatedSize(400, 300, 90))
}
