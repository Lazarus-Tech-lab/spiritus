package ru.spiritus.android.ui.widgets

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Palette
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.typefaceFor
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/*
 * Заготовки обычных экранов (#253): шапка 56 dp с «Назад», тело, загрузка/пусто/ошибка,
 * поле с подписью, ряд чипов.
 */

/** Шапка экрана: «Назад» 48, заголовок 20/700, подзаголовок 13, действия справа. */
class TopBar(parent: LinearLayout, title: CharSequence, onBack: (() -> Unit)?) {
    lateinit var title: TextView
    lateinit var subtitle: TextView
    lateinit var actions: LinearLayout
    val view: LinearLayout = parent.hbox(MATCH, 56.dp) {
        pad(if (onBack == null) 20.dp else 4.dp, 0, 4.dp, 0)
        if (onBack != null) iconButton(R.drawable.ic_back, context.getString(R.string.common_back), { it.text }) { onBack() }
        vbox(0, WRAP) {
            weight = 1f
            margins(start = if (onBack == null) 0 else 4.dp)
            this@TopBar.title = text(title, Type.Dialog) { singleLine() }
            this@TopBar.subtitle = text(null, Type.Subtitle) { singleLine(); color { it.muted }; visible = false }
        }
        this@TopBar.actions = hbox(WRAP, WRAP)
    }

    fun setSubtitle(s: CharSequence?) {
        subtitle.text = s
        subtitle.visible = !s.isNullOrBlank()
    }
}

/** Каркас экрана: шапка + тело. [surf] — фон страниц настроек. */
fun AppScreen.page(
    title: CharSequence,
    surf: Boolean = false,
    ime: Boolean = false,
    onBack: () -> Unit = { close() },
    actions: LinearLayout.() -> Unit = {},
    body: LinearLayout.(TopBar) -> Unit,
): View = context.vbox {
    bg { if (surf) it.surf else it.bg }
    insetsPadding(top = true, bottom = ime, ime = ime)
    val bar = TopBar(this, title, onBack)
    bar.actions.actions()
    body(bar)
}

/** Прокручиваемая страница настроек с группами. */
fun AppScreen.settingsPage(title: CharSequence, ime: Boolean = false, actions: LinearLayout.() -> Unit = {}, body: LinearLayout.() -> Unit): View =
    page(title, surf = true, ime = ime, actions = actions) {
        add(ScrollView(context), MATCH, 0) {
            weight = 1f
            isFillViewport = true
            clipToPadding = false
            if (!ime) insetsPadding(bottom = true)
            addView(context.vbox {
                pad(12.dp, 8.dp, 12.dp, 24.dp)
                body()
                spaced(12.dp)
            }, FrameLayout.LayoutParams(MATCH, WRAP))
        }
    }

/** Промежуток [gap] между детьми колонки (кроме первого). */
fun LinearLayout.spaced(gap: Int) {
    for (i in 1 until childCount) (getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = gap
}

/** Содержимое с состояниями: загрузка / пусто / ошибка с повтором / само содержимое. */
class StateFrame(context: Context, private val content: View) : FrameLayout(context) {
    private val holder = FrameLayout(context)

    init {
        addView(content, LayoutParams(MATCH, MATCH))
        addView(holder, LayoutParams(MATCH, MATCH))
        loading()
    }

    fun loading() = put(context.progress(), 40.dp)
    fun empty(text: CharSequence, action: CharSequence? = null, onAction: (() -> Unit)? = null) =
        put(context.emptyState(text, action, onAction), MATCH)
    fun error(text: CharSequence, onRetry: (() -> Unit)? = null) =
        empty(text, onRetry?.let { context.getString(R.string.common_retry) }, onRetry)

    fun content() {
        holder.removeAllViews()
        holder.visible = false
        content.visible = true
    }

    private fun put(v: View, w: Int) {
        holder.removeAllViews()
        holder.addView(v, LayoutParams(w, WRAP, Gravity.CENTER))
        holder.visible = true
        content.visible = false
    }
}

/** Полоса раздела 8 dp (макет «Новый чат»). */
fun LinearLayout.sectionGap(): View = add(View(context), MATCH, 8.dp) { bg { it.surf } }

fun LinearLayout.sectionTitle(title: CharSequence): TextView = text(title, Type.Section, MATCH) {
    color { it.link }
    pad(20.dp, 14.dp, 20.dp, 6.dp)
}

/** Поле с подписью сверху: фон — [fill], радиус 16. */
fun LinearLayout.labeledField(
    label: CharSequence?,
    value: String = "",
    hint: CharSequence? = null,
    maxLength: Int = 0,
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    lines: Int = 1,
    fill: (Palette) -> Int = { it.surf },
    onChange: (String) -> Unit = {},
): EditText {
    lateinit var field: EditText
    vbox {
        if (label != null) text(label, Type.Subtitle) { color { it.muted }; margins(start = 16.dp, bottom = 6.dp) }
        field = add(textField(context, hint, pill = false), MATCH, WRAP) {
            minimumHeight = 48.dp
            this.inputType = if (lines > 1) inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE else inputType
            if (lines > 1) { maxLines = lines; setPadding(16.dp, 12.dp, 16.dp, 12.dp) } else { setSingleLine(); setPadding(16.dp, 0, 16.dp, 0) }
            typeface = typefaceFor(400)
            if (maxLength > 0) filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            themed { p -> background = roundRect(fill(p), 16f.dp) }
            setText(value)
            onTextChanged(onChange)
        }
    }
    return field
}

fun EditText.onTextChanged(block: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
    override fun afterTextChanged(s: Editable?) = block(s?.toString().orEmpty())
})

/** Строка ошибки: скрыта, пока текста нет. */
fun LinearLayout.errorLine(): TextView = text(null, Type.Preview, MATCH) {
    color { it.danger }
    visible = false
}

fun TextView.setOrHide(s: CharSequence?) { text = s; visible = !s.isNullOrBlank() }

/** Ряд чипов с одним выбранным; переносится по строкам. */
class ChipRow(context: Context, private val labels: List<CharSequence>, selected: Int, private val onPick: (Int) -> Unit) : FlowLayout(context) {
    private val chips = labels.mapIndexed { i, label ->
        TextView(context).also { chip ->
            chip.includeFontPadding = false
            chip.text = label
            chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            chip.gravity = Gravity.CENTER
            chip.minHeight = 36.dp
            chip.minWidth = 48.dp
            chip.setPadding(14.dp, 0, 14.dp, 0)
            chip.isClickable = true
            chip.setOnClickListener { if (this.selected != i) { this.selected = i; onPick(i) } }
            addView(chip, ViewGroup.MarginLayoutParams(WRAP, 36.dp).apply { marginEnd = 8.dp; bottomMargin = 8.dp })
        }
    }
    var selected: Int = selected
        set(value) { field = value; render() }

    init { themed { render() } }

    private fun render() {
        val p = ru.spiritus.android.ui.kit.Theme.palette
        chips.forEachIndexed { i, chip ->
            val on = i == selected
            chip.isSelected = on
            chip.typeface = typefaceFor(if (on) 600 else 400)
            chip.setTextColor(if (on) p.onAccent else p.text)
            chip.background = ru.spiritus.android.ui.kit.rippleBg(roundRect(if (on) p.accent else p.soft, 18f.dp), 18f.dp, p.ripple)
        }
    }
}

/** Раскладка с переносом детей на новую строку. */
open class FlowLayout(context: Context) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val unlimited = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
        val (w, h) = arrange(if (unlimited) Int.MAX_VALUE else width - paddingLeft - paddingRight, widthMeasureSpec, heightMeasureSpec, false)
        setMeasuredDimension(
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) width else w + paddingLeft + paddingRight,
            resolveSize(h + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        arrange(r - l - paddingLeft - paddingRight, 0, 0, true)
    }

    private fun arrange(avail: Int, wSpec: Int, hSpec: Int, layout: Boolean): Pair<Int, Int> {
        var x = 0; var y = 0; var line = 0; var maxW = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            if (!layout) measureChildWithMargins(c, wSpec, 0, hSpec, 0)
            val lp = c.layoutParams as MarginLayoutParams
            val cw = c.measuredWidth + lp.leftMargin + lp.rightMargin
            val ch = c.measuredHeight + lp.topMargin + lp.bottomMargin
            if (x > 0 && x + c.measuredWidth + lp.leftMargin > avail) { x = 0; y += line; line = 0 }
            if (layout) c.layout(paddingLeft + x + lp.leftMargin, paddingTop + y + lp.topMargin,
                paddingLeft + x + lp.leftMargin + c.measuredWidth, paddingTop + y + lp.topMargin + c.measuredHeight)
            x += cw
            line = maxOf(line, ch)
            maxW = maxOf(maxW, x)
        }
        return maxW to (y + line)
    }

    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)
    override fun generateDefaultLayoutParams(): LayoutParams = MarginLayoutParams(WRAP, WRAP)
    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = MarginLayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is MarginLayoutParams
}
