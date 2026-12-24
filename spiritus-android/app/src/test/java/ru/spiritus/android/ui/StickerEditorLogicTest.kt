package ru.spiritus.android.ui


import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #13: чистая геометрия редактора стикера — обрезка, зум, панорама, попадание по подписи. */
class StickerEditorLogicTest {

    private fun assertClose(expected: Float, actual: Float) {
        assertEquals(expected, actual, 0.0001f)
    }

    @Test
    fun coverSizeLandscapeKeepsHeightOne() {
        val (w, h) = stickerCoverSize(100f, 50f, 1f)
        assertClose(2f, w)
        assertClose(1f, h)
    }

    @Test
    fun stickerNameValidation() {
        assertTrue(isValidStickerName("smile_1"))
        assertTrue(isValidStickerName("привет"))
        assertTrue(!isValidStickerName("a"))
        assertTrue(!isValidStickerName("bad name"))
        assertTrue(!isValidStickerName("a".repeat(33)))
    }

    @Test
    fun addEmojiIgnoresBlankDuplicateAndOverflow() {
        assertEquals(listOf("😀"), addEmojiItem(emptyList(), " 😀 "))
        assertEquals(listOf("😀"), addEmojiItem(listOf("😀"), "😀"))
        assertEquals(emptyList<String>(), addEmojiItem(emptyList(), "  "))
        val full = (1..20).map { "e$it" }
        assertEquals(full, addEmojiItem(full, "x"))
    }

    @Test
    fun addKeywordValidatesAndDedupes() {
        assertEquals(listOf("cat"), addKeywordItem(emptyList(), "cat"))
        assertEquals(listOf("cat"), addKeywordItem(listOf("cat"), "CAT"))
        assertEquals(emptyList<String>(), addKeywordItem(emptyList(), "a b"))
    }

    @Test
    fun moveItemReordersWithinBounds() {
        assertEquals(listOf("b", "a", "c"), moveItem(listOf("a", "b", "c"), 1, -1))
        assertEquals(listOf("a", "b", "c"), moveItem(listOf("a", "b", "c"), 0, -1))
        assertEquals(listOf("a", "c", "b"), moveItem(listOf("a", "b", "c"), 1, 1))
    }

    @Test
    fun emojiMetaErrorOrder() {
        assertEquals(EmojiMetaError.NAME, emojiMetaError("", emptyList()))
        assertEquals(EmojiMetaError.EMOJI, emojiMetaError("ok_name", emptyList()))
        assertNull(emojiMetaError("ok_name", listOf("😀")))
    }

    @Test
    fun coverSizePortraitKeepsWidthOne() {
        val (w, h) = stickerCoverSize(50f, 100f, 1f)
        assertClose(1f, w)
        assertClose(2f, h)
    }

    @Test
    fun coverSizeSquareIsExactlyOne() {
        val (w, h) = stickerCoverSize(100f, 100f, 1f)
        assertClose(1f, w)
        assertClose(1f, h)
    }

    @Test
    fun zoomScalesBothSidesProportionally() {
        val base = stickerCoverSize(100f, 50f, 1f)
        val zoomed = stickerCoverSize(100f, 50f, 3f)
        assertClose(base.first * 3f, zoomed.first)
        assertClose(base.second * 3f, zoomed.second)
        // при zoom >= 1 кадр всегда закрыт картиной
        assertTrue(zoomed.first >= 1f && zoomed.second >= 1f)
    }

    @Test
    fun zoomIsClampedBetweenPointTwoAndSix() {
        // картинку можно и уменьшить (0.2×), и увеличить (6×)
        assertClose(0.2f, stickerZoom(0.05f))
        assertClose(0.5f, stickerZoom(0.5f))
        assertClose(1f, stickerZoom(1f))
        assertClose(3.5f, stickerZoom(3.5f))
        assertClose(6f, stickerZoom(99f))
    }

    @Test
    fun coverSizeBelowZoomOneIsSmallerThanFrame() {
        val (w, h) = stickerCoverSize(100f, 100f, 0.5f)
        assertClose(0.5f, w)
        assertClose(0.5f, h)
    }

    @Test
    fun clampPanKeepsFrameCoveredByImage() {
        // широкая картинка: двигаем только по горизонтали
        val (x1, y1) = stickerClampPan(0.5f, -0.3f, 2f, 1f)
        assertClose(0f, x1)
        assertClose(0f, y1)

        // не уносим картину за край кадра
        val (x2, y2) = stickerClampPan(-5f, -5f, 2f, 2f)
        assertClose(-1f, x2)
        assertClose(-1f, y2)
        assertTrue(x2 + 2f >= 1f)
        assertTrue(y2 + 2f >= 1f)
    }

    @Test
    fun clampPanKeepsShrunkenImageInsideFrame() {
        // картинка меньше кадра по горизонтали (0.99): двигаем её внутри кадра
        val (x, y) = stickerClampPan(0.3f, 0.3f, 0.99f, 1.2f)
        assertClose(0.01f, x)
        assertClose(0f, y)

        // уменьшенная картинка не уходит за край кадра ни в одну сторону
        val (x2, y2) = stickerClampPan(-5f, 9f, 0.5f, 0.5f)
        assertClose(0f, x2)
        assertClose(0.5f, y2)
        assertTrue(x2 >= 0f && x2 + 0.5f <= 1f)
        assertTrue(y2 >= 0f && y2 + 0.5f <= 1f)
    }

    @Test
    fun hitTextFindsNearestWithinItsSize() {
        val texts = listOf(
            StickerText("a", 0.5f, 0.5f, 0.2f, 0xFFFFFFFF.toInt()),
            StickerText("b", 0.2f, 0.2f, 0.1f, 0xFF000000.toInt()),
        )
        assertEquals(0, stickerHitText(texts, 0.55f, 0.52f))
        assertEquals(1, stickerHitText(texts, 0.22f, 0.21f))
        assertNull(stickerHitText(texts, 0.9f, 0.1f))
        assertNull(stickerHitText(emptyList(), 0.5f, 0.5f))
    }

    @Test
    fun hitTextPrefersCloserOne() {
        val texts = listOf(
            StickerText("far", 0.4f, 0.5f, 0.3f, 0xFFFFFFFF.toInt()),
            StickerText("near", 0.5f, 0.5f, 0.1f, 0xFF000000.toInt()),
        )
        assertEquals(1, stickerHitText(texts, 0.51f, 0.5f))
    }

    @Test
    fun eraserStrokeIsOpaqueSoDstOutActuallyErases() {
        // Ластик: DST_OUT вырезает по альфе источника — прозрачный color=0 ничего не стирал (#13-фикс).
        val erase = StickerStroke(points = listOf(0f, 0f, 1f, 1f), width = 0.05f, erase = true, color = 0)
        assertEquals(0xFFFFFFFF.toInt(), strokeInk(erase))
        val draw = StickerStroke(points = listOf(0f, 0f, 1f, 1f), width = 0.05f, erase = false, color = 0xFFE53935.toInt())
        assertEquals(0xFFE53935.toInt(), strokeInk(draw))
    }
}
