package ru.spiritus.android.ui.kit

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat

/*
 * DSL сборки экранов на View (#253). Экран строится кодом:
 *
 *   vbox {
 *       text("Заголовок", Type.Screen) { color { it.text } }
 *       hbox(h = 56.dp) { gravity = Gravity.CENTER_VERTICAL; … }
 *   }
 *
 * Размеры — в dp (`16.dp`), цвета — только через роли палитры ([themed], [color], [bg]),
 * чтобы смена темы перекрашивала экран без пересоздания.
 */

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private val density get() = Resources.getSystem().displayMetrics.density
val Int.dp: Int get() = (this * density + 0.5f).toInt()
val Float.dp: Float get() = this * density

// ---------- Типографика ----------

/** Роли текста (размер sp, начертание, межстрочный интервал sp). */
enum class Type(val sizeSp: Float, val weight: Int, val lineSp: Float) {
    /** «Чаты», «Настройки», имя в профиле. */
    Screen(22f, 700, 28f),
    /** «Новый чат», заголовки диалогов. */
    Dialog(20f, 700, 26f),
    /** Имя чата в шапке. */
    Toolbar(17f, 600, 22f),
    /** Заголовок правой панели планшета. */
    Panel(17f, 700, 22f),
    /** Имя в строке ленты, пункты «Новая группа». */
    RowTitle(16f, 600, 21f),
    /** Обычный текст строк, полей ввода, пунктов листа. */
    Body(16f, 400, 21f),
    /** Пункты контекстного меню, текст поста. */
    Menu(15f, 400, 20f),
    /** Текст пузыря (межстрочный 1.35). */
    Bubble(15f, 400, 20.25f),
    /** Превью сообщения, подпись к полю. */
    Preview(14f, 400, 19f),
    /** Вкладки папок, ссылка «N комментариев». */
    Tab(14f, 600, 19f),
    Strong(14f, 700, 19f),
    /** Подзаголовок шапки, значения в настройках. */
    Subtitle(13f, 400, 17f),
    /** Заголовки секций настроек, «Закреплённое сообщение». */
    Section(13f, 700, 17f),
    /** Время в ленте, метки нижней панели. */
    Caption(12f, 400, 16f),
    CaptionBold(12f, 700, 16f),
    /** Плашка даты. */
    Chip(12f, 600, 16f),
    /** Время в пузыре. */
    Time(11f, 400, 14f),
    Badge(12f, 700, 16f),
}

private val typefaces = HashMap<Int, Typeface>()
fun typefaceFor(weight: Int, italic: Boolean = false): Typeface {
    val key = weight * 2 + if (italic) 1 else 0
    return typefaces.getOrPut(key) {
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, weight, italic)
        else Typeface.create(Typeface.DEFAULT, when {
            weight >= 600 && italic -> Typeface.BOLD_ITALIC
            weight >= 600 -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        })
    }
}

/** Применить роль текста; размер учитывает масштаб текста из настроек и пересчитывается вместе с темой. */
fun <T : TextView> T.type(t: Type): T {
    typeface = typefaceFor(t.weight)
    themed {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sizeSp * Theme.textScale)
        val line = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, t.lineSp * Theme.textScale, resources.displayMetrics)
        setLineSpacing(line - paint.fontMetricsInt.let { it.descent - it.ascent }, 1f)
    }
    return this
}

fun TextView.color(role: (Palette) -> Int) = themed { setTextColor(role(it)) }
fun View.bg(role: (Palette) -> Int) = themed { setBackgroundColor(role(it)) }
fun ImageView.tint(role: (Palette) -> Int) = themed { imageTintList = ColorStateList.valueOf(role(it)) }

// ---------- Фон и нажатие ----------

fun roundRect(color: Int, radius: Float = 0f, strokeColor: Int = 0, strokeWidth: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
    }

fun roundRect(color: Int, radii: FloatArray): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadii = radii }

fun oval(color: Int): GradientDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

/** Фон с волной нажатия. [content] = null — прозрачный; [radius] < 0 — без маски (волна по границам). */
fun rippleBg(content: Drawable?, radius: Float = 0f, rippleColor: Int = Theme.palette.ripple): RippleDrawable {
    val mask = if (radius >= 0f) roundRect(0xFFFFFFFF.toInt(), radius) else null
    return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
}

/** Кликабельная область с волной; фон — роль палитры или прозрачный. */
fun View.clickable(radius: Float = 0f, fill: ((Palette) -> Int)? = null, onClick: (View) -> Unit): View {
    themed { p -> background = rippleBg(fill?.let { roundRect(it(p), radius) }, radius, p.ripple) }
    isClickable = true
    isFocusable = true
    setOnClickListener(onClick)
    return this
}

/** Круглая волна без границ (иконки-кнопки). */
fun View.clickableBorderless(onClick: (View) -> Unit): View {
    themed { p -> background = RippleDrawable(ColorStateList.valueOf(p.ripple), null, null) }
    isClickable = true
    isFocusable = true
    setOnClickListener(onClick)
    return this
}

// ---------- Параметры раскладки ----------

/** Добавить View в контейнер с параметрами, подходящими к типу контейнера. */
fun <T : View> ViewGroup.add(v: T, w: Int = MATCH, h: Int = WRAP, init: T.() -> Unit = {}): T {
    val lp = when (this) {
        is LinearLayout -> LinearLayout.LayoutParams(w, h)
        is FrameLayout -> FrameLayout.LayoutParams(w, h)
        else -> ViewGroup.MarginLayoutParams(w, h)
    }
    addView(v, lp)
    v.init()
    return v
}

var View.weight: Float
    get() = (layoutParams as? LinearLayout.LayoutParams)?.weight ?: 0f
    set(value) { (layoutParams as LinearLayout.LayoutParams).weight = value; requestLayout() }

/** gravity внутри родителя (LinearLayout / FrameLayout). */
var View.layoutGravity: Int
    get() = when (val lp = layoutParams) {
        is LinearLayout.LayoutParams -> lp.gravity
        is FrameLayout.LayoutParams -> lp.gravity
        else -> Gravity.NO_GRAVITY
    }
    set(value) {
        when (val lp = layoutParams) {
            is LinearLayout.LayoutParams -> lp.gravity = value
            is FrameLayout.LayoutParams -> lp.gravity = value
        }
        requestLayout()
    }

fun View.margins(start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0) {
    (layoutParams as? ViewGroup.MarginLayoutParams)?.apply {
        marginStart = start; topMargin = top; marginEnd = end; bottomMargin = bottom
    }
    requestLayout()
}

fun View.margins(all: Int) = margins(all, all, all, all)

fun View.size(w: Int, h: Int) {
    layoutParams?.let { it.width = w; it.height = h; requestLayout() }
}

fun View.pad(all: Int) = setPaddingRelative(all, all, all, all)
fun View.pad(h: Int, v: Int) = setPaddingRelative(h, v, h, v)
fun View.pad(start: Int, top: Int, end: Int, bottom: Int) = setPaddingRelative(start, top, end, bottom)

// ---------- Контейнеры ----------

inline fun Context.vbox(init: LinearLayout.() -> Unit = {}): LinearLayout =
    LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; init() }

inline fun Context.hbox(init: LinearLayout.() -> Unit = {}): LinearLayout =
    LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; init() }

inline fun Context.frame(init: FrameLayout.() -> Unit = {}): FrameLayout = FrameLayout(this).apply(init)

inline fun ViewGroup.vbox(w: Int = MATCH, h: Int = WRAP, init: LinearLayout.() -> Unit = {}): LinearLayout =
    add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, w, h).apply(init)

inline fun ViewGroup.hbox(w: Int = MATCH, h: Int = WRAP, init: LinearLayout.() -> Unit = {}): LinearLayout =
    add(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }, w, h).apply(init)

inline fun ViewGroup.frame(w: Int = MATCH, h: Int = WRAP, init: FrameLayout.() -> Unit = {}): FrameLayout =
    add(FrameLayout(context), w, h).apply(init)

/** Растягивающийся промежуток в LinearLayout. */
fun LinearLayout.spacer(): View = add(View(context), 0, 0) { weight = 1f }
fun ViewGroup.gap(size: Int): View = add(View(context), size, size)

// ---------- Элементы ----------

fun Context.textView(text: CharSequence? = null, t: Type = Type.Body, init: TextView.() -> Unit = {}): TextView =
    TextView(this).apply {
        includeFontPadding = false
        this.text = text
        type(t)
        color { it.text }
        init()
    }

fun ViewGroup.text(text: CharSequence? = null, t: Type = Type.Body, w: Int = WRAP, h: Int = WRAP, init: TextView.() -> Unit = {}): TextView =
    add(context.textView(text, t), w, h, init)

fun TextView.singleLine() { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; isSingleLine = true }

fun Context.drawable(@DrawableRes id: Int): Drawable = ContextCompat.getDrawable(this, id)!!.mutate()

fun ViewGroup.icon(@DrawableRes id: Int, size: Int = 24.dp, role: (Palette) -> Int = { it.muted }, init: ImageView.() -> Unit = {}): ImageView =
    add(ImageView(context).apply {
        setImageResource(id)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        tint(role)
    }, size, size, init)

/** Иконка-кнопка 48×48 с круглой волной и подписью для TalkBack. */
fun ViewGroup.iconButton(@DrawableRes id: Int, description: CharSequence, role: (Palette) -> Int = { it.muted }, onClick: (View) -> Unit): ImageView =
    add(ImageView(context).apply {
        setImageResource(id)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = description
        tint(role)
        clickableBorderless(onClick)
    }, 48.dp, 48.dp)

fun ViewGroup.divider(inset: Int = 0): View = add(View(context), MATCH, 1) {
    bg { it.line }
    margins(start = inset)
}

fun View.show(visible: Boolean) { visibility = if (visible) View.VISIBLE else View.GONE }
var View.visible: Boolean
    get() = visibility == View.VISIBLE
    set(value) { visibility = if (value) View.VISIBLE else View.GONE }
