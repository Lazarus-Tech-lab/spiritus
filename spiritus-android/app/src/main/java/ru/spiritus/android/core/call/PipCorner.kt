package ru.spiritus.android.core.call

/** #469: угол экрана, к которому прилипает миниатюра своего видео. Физические углы — RTL не влияет. */
enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT;
    companion object {
        fun parse(s: String?): Corner = values().firstOrNull { it.name == s } ?: BOTTOM_RIGHT
    }
}

/** Отступы системных панелей и панели кнопок (px). */
data class PipInsets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

/** Левый верхний угол миниатюры (px). */
data class PipPos(val x: Int, val y: Int)

/** Ближайший угол к центру миниатюры (cx, cy) в родителе w×h; ровно по центру — нижний правый. */
fun nearestCorner(cx: Float, cy: Float, w: Float, h: Float): Corner {
    val left = cx < w / 2f
    val top = cy < h / 2f
    return when {
        left && top -> Corner.TOP_LEFT
        !left && top -> Corner.TOP_RIGHT
        left -> Corner.BOTTOM_LEFT
        else -> Corner.BOTTOM_RIGHT
    }
}

/** Позиция миниатюры thumbW×thumbH в углу родителя parentW×parentH с учётом [insets] и [margin]. */
fun cornerPosition(corner: Corner, parentW: Int, parentH: Int, thumbW: Int, thumbH: Int, insets: PipInsets, margin: Int): PipPos {
    val leftX = insets.left + margin
    val rightX = parentW - insets.right - margin - thumbW
    val topY = insets.top + margin
    val bottomY = parentH - insets.bottom - margin - thumbH
    return when (corner) {
        Corner.TOP_LEFT -> PipPos(leftX, topY)
        Corner.TOP_RIGHT -> PipPos(rightX, topY)
        Corner.BOTTOM_LEFT -> PipPos(leftX, bottomY)
        Corner.BOTTOM_RIGHT -> PipPos(rightX, bottomY)
    }
}
