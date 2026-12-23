package ru.spiritus.android.ui.settings

import android.app.TimePickerDialog
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlinx.coroutines.flow.combine
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.chat.FlowLayout
import ru.spiritus.android.ui.home.themeModeLabel
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Palettes
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.ThemePrefs
import ru.spiritus.android.ui.theme.VimSchemes
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.topBar

/** Экран настроек: шапка + прокручиваемая колонка групп на фоне surf. */
abstract class SettingsScreenBase : AppScreen() {
    protected abstract val titleRes: Int
    protected lateinit var column: LinearLayout

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(titleRes), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        column = context.vbox {
            pad(12.dp, 8.dp, 12.dp, 24.dp)
            insetsPadding(bottom = true)
        }
        scroll.addView(column)
        content(column)
    }

    protected abstract fun content(col: LinearLayout)

    /** Пересобрать содержимое (после смены значения). */
    protected fun rebuild() {
        column.removeAllViews()
        content(column)
        for (i in 1 until column.childCount) (column.getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = 12.dp
        Theme.apply(column)
    }

    /** Радио-строка: подпись и отметка выбранного. */
    protected fun LinearLayout.radio(label: String, selected: Boolean, onClick: () -> Unit) = hbox {
        minimumHeight = 52.dp
        pad(18.dp, 0, 18.dp, 0)
        text(label, Type.Body) { weight = 1f }
        add(View(context), 20.dp, 20.dp) {
            background = if (selected) android.graphics.drawable.LayerDrawable(arrayOf(oval(Theme.palette.accent), oval(Theme.palette.bg), oval(Theme.palette.accent))).apply {
                setLayerInset(1, 2.dp, 2.dp, 2.dp, 2.dp); setLayerInset(2, 5.dp, 5.dp, 5.dp, 5.dp)
            } else roundRect(0, 10f.dp, Theme.palette.muted, 2.dp)
        }
        clickable { onClick() }
    }
}

/** «Оформление» (#5): режим (система/светлая/тёмная/по расписанию), размер текста, палитра. */
class ThemePickerScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.ThemePicker
    override val titleRes: Int get() = R.string.theme_title
    private var palette = ThemeIds.DEFAULT
    private var mode = ThemeMode.SYSTEM
    private var night = ThemePrefs.DEFAULT_NIGHT_FROM to ThemePrefs.DEFAULT_NIGHT_TO
    private var scale = 1f

    override fun onShown() {
        combine(vm.themePalette, vm.themeMode, vm.nightSchedule, vm.textScale) { p, m, n, s -> listOf(p, m, n, s) }.watch { v ->
            palette = v[0] as String; mode = v[1] as ThemeMode
            @Suppress("UNCHECKED_CAST")
            night = v[2] as Pair<Int, Int>
            scale = v[3] as Float
            rebuild()
        }
    }

    override fun content(col: LinearLayout) {
        col.settingsGroup(string(R.string.theme_mode_title)) {
            for (m in ThemeMode.entries) radio(string(themeModeLabel(m)), m == mode) { vm.setThemeMode(m) }
            if (mode == ThemeMode.SCHEDULE) {
                settingsRow(string(R.string.theme_schedule_dark_from), ThemePrefs.formatMinutes(night.first)) { pickTime(night.first) { vm.setNightSchedule(it, night.second) } }
                settingsRow(string(R.string.theme_schedule_to), ThemePrefs.formatMinutes(night.second)) { pickTime(night.second) { vm.setNightSchedule(night.first, it) } }
            }
        }
        col.settingsGroup(string(R.string.appearance_text_size)) {
            lateinit var label: TextView
            hbox {
                pad(18.dp, 4.dp, 18.dp, 8.dp)
                val bar = SeekBar(context).apply {
                    max = 45
                    progress = ((scale - 0.85f) * 100).toInt().coerceIn(0, 45)
                    progressTintList = android.content.res.ColorStateList.valueOf(Theme.palette.accent)
                    thumbTintList = android.content.res.ColorStateList.valueOf(Theme.palette.accent)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { label.text = "${85 + v}%" }
                        override fun onStartTrackingTouch(s: SeekBar) {}
                        override fun onStopTrackingTouch(s: SeekBar) { vm.setTextScale((85 + s.progress) / 100f) }
                    })
                }
                addView(bar, LinearLayout.LayoutParams(0, WRAP, 1f))
                label = text("${(scale * 100).toInt()}%", Type.Tab) { margins(start = 8.dp) }
            }
            text(string(R.string.theme_preview_text), Type.Bubble, MATCH) { pad(18.dp, 0, 18.dp, 10.dp); color { it.muted } }
        }
        col.settingsGroup(string(R.string.theme_palette_title)) {
            val grid = FlowLayout(context, 10.dp)
            addView(grid, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(16.dp, 6.dp, 16.dp, 12.dp) })
            val dark = Theme.palette.dark
            val options = buildList {
                add(ThemeIds.SPIRITUS to "Spiritus")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(ThemeIds.DYNAMIC to string(R.string.theme_dynamic))
                add(ThemeIds.MATERIAL to string(R.string.theme_material))
                for (v in VimSchemes) add(ThemeIds.vim(v.name) to v.label)
            }
            val w = ((context.resources.displayMetrics.widthPixels.coerceAtMost(720.dp)) - 24.dp - 32.dp - 20.dp) / 3
            for ((id, label) in options) {
                val pal = Palettes.resolve(context, id, dark)
                val chosen = ThemePrefs.split(palette).first == id
                grid.addView(context.vbox {
                    pad(10.dp, 10.dp, 10.dp, 10.dp)
                    background = roundRect(pal.bg, 16f.dp, if (chosen) Theme.palette.accent else Theme.palette.line, if (chosen) 3.dp else 1.dp)
                    hbox {
                        add(View(context), 0, 18.dp) { weight = 1f; background = roundRect(pal.bubbleIn, 9f.dp, pal.line, 1) }
                    }
                    hbox {
                        margins(top = 6.dp)
                        add(View(context), 0, 0) { weight = 1f }
                        add(View(context), 0, 18.dp) { weight = 2f; background = roundRect(pal.bubbleOut, 9f.dp) }
                    }
                    addView(context.textView(label, Type.CaptionBold).apply { setTextColor(pal.text); gravity = Gravity.CENTER; maxLines = 1 },
                        LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 8.dp })
                    clickable(16f.dp) { vm.setThemePalette(id) }
                    contentDescription = label
                }, LinearLayout.LayoutParams(w, WRAP))
            }
        }
        // #395: иконка приложения — два варианта, тематическая (Monet) повторяет выбранный
        col.settingsGroup(string(R.string.app_icon_title)) {
            val current = ru.spiritus.android.core.AppIcon.current(context)
            for ((variant, label, icon) in listOf(
                Triple(ru.spiritus.android.core.AppIconVariant.STANDARD, R.string.app_icon_standard, R.mipmap.ic_launcher),
                Triple(ru.spiritus.android.core.AppIconVariant.MINIMAL, R.string.app_icon_minimal, R.mipmap.ic_launcher_minimal),
            )) {
                hbox {
                    minimumHeight = 64.dp
                    pad(14.dp, 6.dp, 18.dp, 6.dp)
                    gravity = Gravity.CENTER_VERTICAL
                    add(android.widget.ImageView(context).apply { setImageResource(icon) }, 48.dp, 48.dp)
                    text(string(label), Type.Body) { weight = 1f; margins(start = 14.dp) }
                    val selected = variant == current
                    add(View(context), 20.dp, 20.dp) {
                        background = if (selected) android.graphics.drawable.LayerDrawable(arrayOf(oval(Theme.palette.accent), oval(Theme.palette.bg), oval(Theme.palette.accent))).apply {
                            setLayerInset(1, 2.dp, 2.dp, 2.dp, 2.dp); setLayerInset(2, 5.dp, 5.dp, 5.dp, 5.dp)
                        } else roundRect(0, 10f.dp, Theme.palette.muted, 2.dp)
                    }
                    clickable {
                        ru.spiritus.android.core.AppIcon.set(context, variant)
                        rebuild()
                    }
                    contentDescription = string(label)
                }
            }
            text(string(R.string.app_icon_hint), Type.Caption, MATCH) { pad(18.dp, 2.dp, 18.dp, 10.dp); color { it.muted } }
        }
    }

    private fun pickTime(minutes: Int, onPick: (Int) -> Unit) {
        TimePickerDialog(context, { _, h, m -> onPick(h * 60 + m) }, minutes / 60, minutes % 60, true).show()
    }
}

/** «Язык»: как в системе / русский / English (смена пересоздаёт Activity). */
class LanguagePickerScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.LanguagePicker
    override val titleRes: Int get() = R.string.settings_language
    private var current = "system"

    override fun onShown() { vm.language.watch { current = it; rebuild() } }

    override fun content(col: LinearLayout) {
        col.settingsGroup(null) {
            for ((id, label) in listOf("system" to R.string.language_system, "ru" to R.string.language_ru, "en" to R.string.language_en)) {
                radio(string(label), current == id) { vm.setLanguage(id) }
            }
        }
    }
}
