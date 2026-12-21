package ru.spiritus.android.core

/**
 * #167: геометрия редактора фото. Рамка кадрирования — в долях (0..1) повёрнутого изображения.
 */
object PhotoEditLogic {
    data class NRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
    }

    enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    val FULL = NRect(0f, 0f, 1f, 1f)
    const val MIN_SIZE = 0.1f

    /** Тянем угол рамки на (dx, dy) в долях; рамка не меньше [MIN_SIZE] и не выходит за изображение. */
    fun dragCorner(r: NRect, corner: Corner, dx: Float, dy: Float, min: Float = MIN_SIZE): NRect = when (corner) {
        Corner.TOP_LEFT -> r.copy(
            left = (r.left + dx).coerceIn(0f, r.right - min),
            top = (r.top + dy).coerceIn(0f, r.bottom - min)
        )
        Corner.TOP_RIGHT -> r.copy(
            right = (r.right + dx).coerceIn(r.left + min, 1f),
            top = (r.top + dy).coerceIn(0f, r.bottom - min)
        )
        Corner.BOTTOM_LEFT -> r.copy(
            left = (r.left + dx).coerceIn(0f, r.right - min),
            bottom = (r.bottom + dy).coerceIn(r.top + min, 1f)
        )
        Corner.BOTTOM_RIGHT -> r.copy(
            right = (r.right + dx).coerceIn(r.left + min, 1f),
            bottom = (r.bottom + dy).coerceIn(r.top + min, 1f)
        )
    }

    /** Сдвиг всей рамки без выхода за края. */
    fun move(r: NRect, dx: Float, dy: Float): NRect {
        val mx = dx.coerceIn(-r.left, 1f - r.right)
        val my = dy.coerceIn(-r.top, 1f - r.bottom)
        return NRect(r.left + mx, r.top + my, r.right + mx, r.bottom + my)
    }

    /** Ближайший угол к точке (доли), если он в радиусе [radius]; иначе null. */
    fun cornerAt(r: NRect, x: Float, y: Float, radius: Float): Corner? {
        val corners = listOf(
            Corner.TOP_LEFT to (r.left to r.top), Corner.TOP_RIGHT to (r.right to r.top),
            Corner.BOTTOM_LEFT to (r.left to r.bottom), Corner.BOTTOM_RIGHT to (r.right to r.bottom)
        )
        return corners.map { (c, p) -> c to ((p.first - x) * (p.first - x) + (p.second - y) * (p.second - y)) }
            .filter { it.second <= radius * radius }
            .minByOrNull { it.second }?.first
    }

    /** Поворот на 90° по часовой: рамка поворачивается вместе с изображением. */
    fun rotateRect(r: NRect): NRect = NRect(1f - r.bottom, r.left, 1f - r.top, r.right)

    /** Точка (доли) при повороте изображения на 90° по часовой. */
    fun rotatePoint(x: Float, y: Float): Pair<Float, Float> = (1f - y) to x

    fun rotatedSize(w: Int, h: Int, degrees: Int): Pair<Int, Int> =
        if ((degrees / 90) % 2 == 0) w to h else h to w

    /** Верхний (последний нарисованный) слой, под точкой; null — мимо всех. */
    fun hitTop(rects: List<NRect>, x: Float, y: Float, slop: Float = 0f): Int? {
        for (i in rects.indices.reversed()) {
            val r = rects[i]
            if (x >= r.left - slop && x <= r.right + slop && y >= r.top - slop && y <= r.bottom + slop) return i
        }
        return null
    }

    /** Центр слоя после сдвига — не уводим за изображение. */
    fun moveCenter(x: Float, y: Float, dx: Float, dy: Float): Pair<Float, Float> =
        (x + dx).coerceIn(0f, 1f) to (y + dy).coerceIn(0f, 1f)
}
