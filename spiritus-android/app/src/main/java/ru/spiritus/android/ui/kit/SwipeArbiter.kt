package ru.spiritus.android.ui.kit

import android.view.View
import android.view.ViewGroup

/**
 * #488: потомок, которому принадлежит горизонтальный жест вправо (т.е. «назад» по его содержимому:
 * вкладка не первая, лента прокручена и т.п.). Навигатор не перехватывает такой жест под свайп назад.
 */
interface HorizontalSwipeOwner {
    fun ownsSwipeRight(): Boolean
}

/** Геометрия узла в системе координат родителя; `null` вместо неё — узел невидим/пропускается. */
data class NodeBox(
    val left: Float, val top: Float, val width: Float, val height: Float,
    val scrollX: Float = 0f, val scrollY: Float = 0f,
    val translationX: Float = 0f, val translationY: Float = 0f,
)

/**
 * Есть ли под точкой (x, y) — в координатах родителя [root] — узел, владеющий жестом вправо.
 * Обобщено по узлу, чтобы тестировать без View. Дети перебираются сверху вниз (с конца).
 */
fun <N> childOwnsSwipeRight(
    root: N, x: Float, y: Float,
    children: (N) -> List<N>,
    box: (N) -> NodeBox?,
    owns: (N) -> Boolean,
): Boolean {
    val b = box(root) ?: return false
    val lx = x - b.left - b.translationX
    val ly = y - b.top - b.translationY
    if (lx < 0f || ly < 0f || lx >= b.width || ly >= b.height) return false
    if (owns(root)) return true
    val cx = lx + b.scrollX
    val cy = ly + b.scrollY
    return children(root).asReversed().any { childOwnsSwipeRight(it, cx, cy, children, box, owns) }
}

/** Версия для реальных View: [root] — экран, (x, y) — в координатах его родителя. */
fun viewOwnsSwipeRight(root: View, x: Float, y: Float): Boolean = childOwnsSwipeRight<View>(
    root, x, y,
    children = { v -> if (v is ViewGroup) (0 until v.childCount).map { v.getChildAt(it) } else emptyList() },
    box = { v ->
        if (v.visibility != View.VISIBLE) null
        else NodeBox(v.left.toFloat(), v.top.toFloat(), v.width.toFloat(), v.height.toFloat(),
            v.scrollX.toFloat(), v.scrollY.toFloat(), v.translationX, v.translationY)
    },
    owns = { v -> v.canScrollHorizontally(-1) || (v is HorizontalSwipeOwner && v.ownsSwipeRight()) },
)
