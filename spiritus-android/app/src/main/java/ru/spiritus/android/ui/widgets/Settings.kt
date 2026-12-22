package ru.spiritus.android.ui.widgets

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.blend
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.kit.withAlpha

/*
 * Карточки настроек по макету #253 (§2.7): группа — белая карточка радиусом 20 на фоне surf,
 * заголовок 13/700 акцентом, строки ≥48 dp: подпись 16 sp, значение 13 sp muted (по умолчанию «›»).
 */

/** Группа настроек. [compact] — планшетный вариант (строки 42 dp, 15 sp). */
fun ViewGroup.settingsGroup(title: CharSequence?, compact: Boolean = false, init: LinearLayout.() -> Unit): LinearLayout = vbox {
    pad(0, 6.dp, 0, 6.dp)
    themed { p -> background = roundRect(p.bg, 20f.dp) }
    setTag(R.id.kit_settings_compact, compact)
    if (title != null) text(title, Type.Section, MATCH) {
        color { it.link }
        pad(if (compact) 20.dp else 18.dp, if (compact) 8.dp else 10.dp, 18.dp, if (compact) 2.dp else 4.dp)
    }
    init()
}

private val LinearLayout.compact: Boolean get() = getTag(R.id.kit_settings_compact) == true

/** Строка: подпись слева, значение справа («›», если значения нет). */
fun LinearLayout.settingsRow(
    label: CharSequence,
    value: CharSequence? = null,
    subtitle: CharSequence? = null,
    iconRes: Int = 0,
    danger: Boolean = false,
    onClick: (() -> Unit)?,
): SettingsRowView {
    val c = compact
    val row = SettingsRowView(this, label, value, subtitle, iconRes, danger, c)
    if (onClick != null) row.view.clickable { onClick() }
    return row
}

class SettingsRowView(parent: LinearLayout, label: CharSequence, value: CharSequence?, subtitle: CharSequence?, iconRes: Int, danger: Boolean, compact: Boolean) {
    lateinit var label: TextView
    lateinit var value: TextView
    var subtitle: TextView? = null
    val view: LinearLayout = parent.hbox {
        minimumHeight = if (compact) 42.dp else 48.dp
        pad(if (compact) 20.dp else 18.dp, 4.dp, if (compact) 20.dp else 18.dp, 4.dp)
        if (iconRes != 0) {
            icon(iconRes, 22.dp, { if (danger) it.danger else it.muted })
            margins(0)
        }
        vbox(0, WRAP) {
            weight = 1f
            if (iconRes != 0) margins(start = 16.dp)
            this@SettingsRowView.label = text(label, if (compact) Type.Menu else Type.Body) { color { if (danger) it.danger else it.text } }
            if (subtitle != null) this@SettingsRowView.subtitle = text(subtitle, Type.Subtitle) { color { it.muted }; margins(top = 2.dp) }
        }
        this@SettingsRowView.value = text(value ?: "›", if (value == null) Type.Body else Type.Subtitle) {
            color { it.muted }
            margins(start = 12.dp)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = 180.dp
        }
    }

    fun setValue(v: CharSequence?) {
        value.text = v ?: "›"
    }
}

/** Строка-переключатель. */
fun LinearLayout.switchRow(label: CharSequence, subtitle: CharSequence? = null, checked: Boolean, onChange: (Boolean) -> Unit): CompoundButton {
    lateinit var sw: CompoundButton
    hbox {
        minimumHeight = if (compact) 42.dp else 52.dp
        pad(if (compact) 20.dp else 18.dp, 4.dp, 12.dp, 4.dp)
        vbox(0, WRAP) {
            weight = 1f
            text(label, if (compact) Type.Menu else Type.Body)
            if (subtitle != null) text(subtitle, Type.Subtitle) { color { it.muted }; margins(top = 2.dp) }
        }
        sw = add(themedSwitch(context), WRAP, WRAP) { isChecked = checked }
        sw.setOnCheckedChangeListener { _, v -> onChange(v) }
        clickable { sw.toggle() }
    }
    return sw
}

fun themedSwitch(context: Context): CompoundButton = ToggleView(context).apply { themed { invalidate() } }

/**
 * Переключатель макета: дорожка 44×26, круглая ручка 20. Свой вместо системного Switch —
 * тот красит дорожку полупрозрачно и подрезает её под ручкой. Роль для TalkBack — Switch.
 */
@SuppressLint("ViewConstructor")
private class ToggleView(context: Context) : CompoundButton(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val evaluator = ArgbEvaluator()
    private var shift = 0f
    private var animator: ValueAnimator? = null

    init {
        background = null
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(52.dp, widthMeasureSpec), resolveSize(40.dp, heightMeasureSpec))

    override fun setChecked(checked: Boolean) {
        val changed = checked != isChecked
        super.setChecked(checked)
        if (!changed) return
        val to = if (checked) 1f else 0f
        animator?.cancel()
        if (!isLaidOut) { shift = to; invalidate(); return }
        animator = ValueAnimator.ofFloat(shift, to).apply {
            duration = 150
            addUpdateListener { shift = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val p = Theme.palette
        val left = (width - 44.dp) / 2f
        val top = (height - 26.dp) / 2f
        val white = 0xFFFFFFFF.toInt()
        val dim = if (isEnabled) 1f else 0.5f
        paint.color = withAlpha(evaluator.evaluate(shift, blend(p.bg, p.muted, 0.45f), p.accent) as Int, dim)
        canvas.drawRoundRect(left, top, left + 44.dp, top + 26.dp, 13f.dp, 13f.dp, paint)
        paint.color = if (p.dark) evaluator.evaluate(shift, p.text, p.onAccent) as Int else white
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val at = if (rtl) 1f - shift else shift
        canvas.drawCircle(left + 13.dp + 18.dp * at, top + 13.dp, 10f.dp, paint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.end()
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.Switch::class.java.name
}

/** Колонка групп на фоне surf с отступами 12 и промежутком 12 (макет). */
fun ViewGroup.settingsColumn(init: LinearLayout.() -> Unit): LinearLayout = vbox {
    pad(12.dp, 0, 12.dp, 24.dp)
    init()
    for (i in 1 until childCount) (getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = 12.dp
}
