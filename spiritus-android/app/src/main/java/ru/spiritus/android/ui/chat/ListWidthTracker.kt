package ru.spiritus.android.ui.chat

import android.view.View
import androidx.recyclerview.widget.RecyclerView

/**
 * #601: ширина ленты для расчёта пузырей. До layout берём ширину родителя (а не экрана — на планшете
 * лента уже экрана), а при смене реальной ширины перепривязываем строки, иначе у них остаётся старый maxW.
 */
class ListWidthTracker(private val list: RecyclerView) {
    private var boundWidth = 0

    /** Ширина, по которой привязывается строка; запоминаем, чтобы заметить расхождение после layout. */
    fun width(): Int {
        val w = list.width.takeIf { it > 0 }
            ?: (list.parent as? View)?.width?.takeIf { it > 0 }
            ?: list.context.resources.displayMetrics.widthPixels
        boundWidth = w
        return w
    }

    fun attach() {
        list.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            val w = right - left
            val oldW = oldRight - oldLeft
            // Строки в этом же проходе уже могли привязаться к новой ширине (boundWidth == w), поэтому
            // сравниваем с прошлой шириной layout; при первом layout — с шириной, по которой привязывали.
            val changed = if (oldW > 0) w != oldW else w != boundWidth
            if (w > 0 && changed) {
                boundWidth = w
                list.post {
                    val n = list.adapter?.itemCount ?: 0
                    if (n > 0) list.adapter?.notifyItemRangeChanged(0, n)
                }
            }
        }
    }
}
