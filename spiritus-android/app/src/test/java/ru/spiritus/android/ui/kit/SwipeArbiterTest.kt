package ru.spiritus.android.ui.kit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #488: hit-test владельцев горизонтального жеста без View. */
class SwipeArbiterTest {
    private class N(
        val box: NodeBox?, val owns: Boolean = false, val kids: List<N> = emptyList(),
    )

    private fun hit(root: N, x: Float, y: Float) =
        childOwnsSwipeRight(root, x, y, { it.kids }, { it.box }, { it.owns })

    private fun box(l: Float, t: Float, w: Float, h: Float) = NodeBox(l, t, w, h)

    @Test fun noOwners_swipeBackAllowed() {
        val root = N(box(0f, 0f, 100f, 100f), kids = listOf(N(box(0f, 0f, 50f, 50f))))
        assertFalse(hit(root, 10f, 10f))
    }

    @Test fun ownerUnderPoint_blocks() {
        val root = N(box(0f, 0f, 100f, 100f), kids = listOf(N(box(10f, 10f, 50f, 50f), owns = true)))
        assertTrue(hit(root, 20f, 20f))
    }

    @Test fun ownerOutsidePoint_allows() {
        val root = N(box(0f, 0f, 100f, 100f), kids = listOf(N(box(10f, 10f, 30f, 30f), owns = true)))
        assertFalse(hit(root, 80f, 80f))
    }

    @Test fun invisibleOwner_ignored() {
        val root = N(box(0f, 0f, 100f, 100f), kids = listOf(N(null, owns = true)))
        assertFalse(hit(root, 20f, 20f))
    }

    @Test fun nestedWithScrollOffset() {
        val inner = N(box(0f, 200f, 50f, 50f), owns = true)
        val scroller = N(NodeBox(0f, 0f, 100f, 100f, scrollY = 180f), kids = listOf(inner))
        val root = N(box(0f, 0f, 100f, 100f), kids = listOf(scroller))
        assertTrue(hit(root, 10f, 30f))
        assertFalse(hit(root, 10f, 5f))
    }

    @Test fun translationShiftsHit() {
        val child = N(NodeBox(0f, 0f, 50f, 50f, translationX = 60f), owns = true)
        val root = N(box(0f, 0f, 200f, 100f), kids = listOf(child))
        assertFalse(hit(root, 10f, 10f))
        assertTrue(hit(root, 70f, 10f))
    }
}
