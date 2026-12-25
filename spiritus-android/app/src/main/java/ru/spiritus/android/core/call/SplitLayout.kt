package ru.spiritus.android.core.call

/**
 * #472: разделение экрана видеозвонка 50/50 (только планшет). Сторона хранится относительно ориентации:
 * FIRST — слева (горизонтально) / сверху (вертикально), SECOND — справа / снизу; при повороте
 * лево↔верх, право↔низ. NONE — обычная миниатюра в углу.
 */
enum class SplitSide {
    NONE, FIRST, SECOND;
    companion object {
        fun parse(s: String?): SplitSide = values().firstOrNull { it.name == s } ?: NONE
    }
}

/** Прямоугольник в px: [left, right) × [top, bottom). */
data class SplitRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Раскладка при разделении: [thumb] — окно перетащенного видео (у края), [big] — вторая половина. */
data class SplitRects(val thumb: SplitRect, val big: SplitRect)

/**
 * Режим после отпускания миниатюры с центром (cx, cy) в родителе w×h. Горизонтальная ориентация (w > h) —
 * только левый/правый край, вертикальная — только верхний/нижний. Разделение включается, когда центр
 * дотащен до [edgePx] от края; [edgePx] берут меньше расстояния от края до центра миниатюры в углу
 * (отступ + пол-ширины), чтобы обычный сдвиг в угол его не включал. Не на планшете разделения нет.
 */
fun splitSideForDrop(cx: Float, cy: Float, w: Float, h: Float, tablet: Boolean, edgePx: Float): SplitSide {
    if (!tablet || w <= 0f || h <= 0f) return SplitSide.NONE
    val (pos, size) = if (w > h) cx to w else cy to h
    return when {
        pos < edgePx -> SplitSide.FIRST
        pos > size - edgePx -> SplitSide.SECOND
        else -> SplitSide.NONE
    }
}

/**
 * Две половины 50/50 области w×(h − [bottomReserve]); снизу [bottomReserve] остаётся под панель кнопок
 * (миниатюра рисуется поверх неё). Для [SplitSide.NONE] — null. Нечётный пиксель достаётся второй половине.
 */
fun splitRects(side: SplitSide, w: Int, h: Int, bottomReserve: Int = 0): SplitRects? {
    val ah = h - bottomReserve
    if (side == SplitSide.NONE || w <= 0 || ah <= 0) return null
    return if (w > ah) {
        val mid = w / 2
        val a = SplitRect(0, 0, mid, ah); val b = SplitRect(mid, 0, w, ah)
        if (side == SplitSide.FIRST) SplitRects(a, b) else SplitRects(b, a)
    } else {
        val mid = ah / 2
        val a = SplitRect(0, 0, w, mid); val b = SplitRect(0, mid, w, ah)
        if (side == SplitSide.FIRST) SplitRects(a, b) else SplitRects(b, a)
    }
}
