package ru.spiritus.android.ui.kit

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import ru.spiritus.android.R

/**
 * Текущая тема UI на View (#253). Одна Activity — одна тема, поэтому состояние глобальное.
 *
 * View не красят себя напрямую цветом: они регистрируют правило [themed] (`v.themed { p -> … }`).
 * Правило применяется сразу и повторяется при смене палитры или масштаба текста —
 * [apply] обходит дерево и перекрашивает всё на месте, без пересоздания экранов
 * (прокрутка, ввод и состояние держателей сохраняются).
 */
object Theme {
    var palette: Palette = Palettes.material(false)
        private set
    /** Масштаб текста из настроек (0.85…1.3). */
    var textScale: Float = 1f
        private set

    private val roots = LinkedHashSet<View>()
    private val listeners = ArrayList<() -> Unit>()

    fun update(newPalette: Palette, newScale: Float) {
        if (newPalette == palette && newScale == textScale) return
        palette = newPalette
        textScale = newScale
        for (r in roots.toList()) apply(r)
        for (l in listeners.toList()) l()
    }

    /** Корни, которые перекрашиваются при смене темы (окно Activity, диалоги, попапы). */
    fun register(root: View) { roots += root }
    fun unregister(root: View) { roots -= root }

    fun onChange(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    /** Повторить правила [themed] во всём поддереве. */
    fun apply(root: View) {
        @Suppress("UNCHECKED_CAST")
        (root.getTag(R.id.kit_theme_rules) as? List<(Palette) -> Unit>)?.forEach { it(palette) }
        if (root is RecyclerView) {
            // Невидимые переиспользуемые строки перекрасятся при следующей привязке.
            root.recycledViewPool.clear()
            root.adapter?.let { if (root.childCount > 0) it.notifyItemRangeChanged(0, it.itemCount) }
        }
        if (root is ViewGroup) for (i in 0 until root.childCount) apply(root.getChildAt(i))
    }
}

/** Правило окраски View: вызывается сразу и при каждой смене темы. */
fun <V : View> V.themed(rule: V.(Palette) -> Unit): V {
    @Suppress("UNCHECKED_CAST")
    val list = (getTag(R.id.kit_theme_rules) as? MutableList<(Palette) -> Unit>) ?: ArrayList<(Palette) -> Unit>().also {
        setTag(R.id.kit_theme_rules, it)
    }
    val r: (Palette) -> Unit = { p -> rule(p) }
    list += r
    r(Theme.palette)
    return this
}
