package ru.spiritus.android.ui.kit

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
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

/** Системные панели + tappableElement (док-бар/taskbar планшета, Android 12L+) + вырез (#580). */
private val BARS_MASK = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.tappableElement() or WindowInsetsCompat.Type.displayCutout()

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
        val bars = insets.getInsets(BARS_MASK)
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

/**
 * Отступы под системные панели и клавиатуру, но нижний — **плавно, вместе с анимацией клавиатуры**
 * (#257: окно edge-to-edge получает промежуточные отступы IME только через анимационный колбэк, без
 * него отступ прыгал сразу в конечное значение). [reserved] — сколько места снизу уже занято своей
 * панелью (эмодзи): нижний отступ = max(навигация, клавиатура − reserved), и при смене «панель ⇄
 * клавиатура» поле ввода стоит на месте. [onIme] — высота клавиатуры и идёт ли анимация.
 */
fun View.imeSmoothPadding(reserved: () -> Int = { 0 }, onIme: ((ime: Int, animating: Boolean) -> Unit)? = null) {
    val base = basePadding()
    var animating = false
    val imeType = WindowInsetsCompat.Type.ime()
    fun apply(insets: WindowInsetsCompat) {
        val bars = insets.getInsets(BARS_MASK)
        val ime = insets.getInsets(imeType).bottom
        setPadding(base.l + bars.left, base.t, base.r + bars.right, base.b + maxOf(bars.bottom, ime - reserved()))
        onIme?.invoke(ime, animating)
    }
    ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets -> if (!animating) apply(insets); insets }
    ViewCompat.setWindowInsetsAnimationCallback(this, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        override fun onPrepare(animation: WindowInsetsAnimationCompat) {
            if (animation.typeMask and imeType != 0) animating = true
        }
        override fun onProgress(insets: WindowInsetsCompat, running: MutableList<WindowInsetsAnimationCompat>): WindowInsetsCompat {
            if (running.any { it.typeMask and imeType != 0 }) apply(insets)
            return insets
        }
        override fun onEnd(animation: WindowInsetsAnimationCompat) {
            if (animation.typeMask and imeType == 0) return
            animating = false
            ViewCompat.getRootWindowInsets(this@imeSmoothPadding)?.let { apply(it) }
        }
    })
    requestApplyInsetsWhenAttached()
}

/** Пересчитать отступы [imeSmoothPadding] (поменялось занятое место снизу). */
fun View.reapplyInsets() { ViewCompat.getRootWindowInsets(this)?.let { ViewCompat.dispatchApplyWindowInsets(this, it) } }
