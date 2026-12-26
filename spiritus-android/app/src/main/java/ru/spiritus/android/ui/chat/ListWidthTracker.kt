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
        list.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val w = right - left
            if (w > 0 && w != boundWidth) {
                boundWidth = w
                list.post {
                    val n = list.adapter?.itemCount ?: 0
                    if (n > 0) list.adapter?.notifyItemRangeChanged(0, n)
                }
            }
        }
    }
}
