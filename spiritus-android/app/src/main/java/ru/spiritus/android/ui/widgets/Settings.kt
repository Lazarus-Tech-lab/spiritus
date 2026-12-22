package ru.spiritus.android.ui.widgets

import android.content.res.ColorStateList
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Palette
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

fun themedSwitch(context: android.content.Context): CompoundButton = android.widget.Switch(context).apply {
    themed { p -> applySwitchColors(this, p) }
}

fun applySwitchColors(sw: CompoundButton, p: Palette) {
    if (sw !is android.widget.Switch) return
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    sw.thumbTintList = ColorStateList(states, intArrayOf(p.onAccent.let { if (p.dark) p.onAccent else 0xFFFFFFFF.toInt() }, blend(p.bg, p.muted, 0.6f)))
    sw.trackTintList = ColorStateList(states, intArrayOf(p.accent, withAlpha(p.muted, 0.35f)))
}

/** Колонка групп на фоне surf с отступами 12 и промежутком 12 (макет). */
fun ViewGroup.settingsColumn(init: LinearLayout.() -> Unit): LinearLayout = vbox {
    pad(12.dp, 0, 12.dp, 24.dp)
    init()
    for (i in 1 until childCount) (getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = 12.dp
}
