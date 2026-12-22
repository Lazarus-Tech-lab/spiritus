package ru.spiritus.android.ui.kit

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/*
 * Отступы под системные панели (#253). Окно рисуется под статус-баром и навигацией
 * (edge-to-edge), поэтому каждый экран сам решает, какие края отодвигать.
 * Отступы добавляются к исходному padding View, а не заменяют его.
 */

private data class BasePadding(val l: Int, val t: Int, val r: Int, val b: Int)

private fun View.basePadding(): BasePadding {
    val key = ru.spiritus.android.R.id.kit_base_padding
    return (getTag(key) as? BasePadding) ?: BasePadding(paddingLeft, paddingTop, paddingRight, paddingBottom).also { setTag(key, it) }
}

/**
 * Отодвинуть содержимое от системных панелей. [ime] — учитывать клавиатуру снизу
 * (для экранов с полем ввода: нижний отступ = max(навигация, клавиатура)).
 */
fun View.insetsPadding(
    top: Boolean = false,
    bottom: Boolean = false,
    start: Boolean = true,
    end: Boolean = true,
    ime: Boolean = false,
) {
    val base = basePadding()
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val imeInsets = if (ime) insets.getInsets(WindowInsetsCompat.Type.ime()) else Insets.NONE
        val rtl = v.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = if ((if (rtl) end else start)) bars.left else 0
        val right = if ((if (rtl) start else end)) bars.right else 0
        v.setPadding(
            base.l + left,
            base.t + if (top) bars.top else 0,
            base.r + right,
            base.b + if (bottom || ime) maxOf(if (bottom) bars.bottom else 0, imeInsets.bottom) else 0,
        )
        insets
    }
    requestApplyInsetsWhenAttached()
}

fun View.requestApplyInsetsWhenAttached() {
    if (isAttachedToWindow) requestApplyInsets()
    else addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { v.removeOnAttachStateChangeListener(this); v.requestApplyInsets() }
        override fun onViewDetachedFromWindow(v: View) {}
    })
}

/** Высота клавиатуры сейчас (0 — скрыта). */
fun View.imeHeight(): Int = ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
