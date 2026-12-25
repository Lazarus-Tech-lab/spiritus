package ru.spiritus.android.ui

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Чистая логика пагинации/папок/выбора галереи (#588). */
@RunWith(RobolectricTestRunner::class)
class GalleryPagingTest {
    private fun u(n: Int) = Uri.parse("content://media/$n")
    private fun item(n: Int) = GalleryItem(u(n), false)

    @Test fun loadMoreNearEnd() {
        assertTrue(shouldLoadMore(lastVisible = 70, loaded = 90, total = 500, loading = false))
        assertFalse(shouldLoadMore(10, 90, 500, false))
        assertFalse(shouldLoadMore(80, 90, 500, true))
        assertFalse(shouldLoadMore(89, 90, 90, false))
    }

    @Test fun appendSkipsDuplicates() {
        val r = appendPage(listOf(item(1), item(2)), listOf(item(2), item(3)))
        assertEquals(listOf(u(1), u(2), u(3)), r.map { it.uri })
    }

    @Test fun bucketsAllFirstThenByCount() {
        val rows = listOf(
            Triple(1L, "Camera", u(1)), Triple(2L, "Screens", u(2)),
            Triple(2L, "Screens", u(3)), Triple(2L, "Screens", u(4)),
        )
        val b = buildBuckets(rows, "All")
        assertNull(b[0].id); assertEquals(4, b[0].count); assertEquals("All", b[0].name)
        assertEquals(listOf("Screens", "Camera"), b.drop(1).map { it.name })
        assertEquals(u(2), b[1].cover)
    }

    @Test fun selectionSurvivesAndToggles() {
        val s = toggleSelection(toggleSelection(emptyList(), u(1)), u(2))
        assertEquals(listOf(u(1), u(2)), s)
        assertEquals(listOf(u(2)), toggleSelection(s, u(1)))
    }
}
