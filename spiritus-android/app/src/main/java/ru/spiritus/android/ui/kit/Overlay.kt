package ru.spiritus.android.ui.kit

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.R

/**
 * Модальные слои поверх экранов (#253): нижний лист, диалог, меню. Рисуются в корне Activity
 * своей палитрой (системный AlertDialog не знает про темы приложения). «Назад» закрывает верхний слой.
 */
class OverlayHost(private val root: FrameLayout) {
    private val stack = ArrayList<Overlay>()
    val isEmpty: Boolean get() = stack.isEmpty()

    /** Корень, в который добавляются слои (для координат). */
    val rootView: FrameLayout get() = root
    private val blurred = ArrayList<View>()

    /** Сколько видов сейчас размыто (для тестов: после закрытия всегда 0). */
    val blurredCount: Int get() = blurred.size
    fun isBlurred(v: View): Boolean = v in blurred

    fun show(o: Overlay) {
        // #302: просмотр фото/видео, меню, листы и диалоги открываются без клавиатуры (диалог с полем
        // ввода откроет её сам после показа).
        hideKeyboard(root)
        stack += o
        o.host = this
        val v = o.view // строит содержимое (координаты считаются до добавления)
        if (o.blurBehind) applyBlur(v)
        root.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        Theme.apply(o.view)
        o.animateIn()
    }

    fun remove(o: Overlay) {
        stack -= o
        root.removeView(o.view)
        if (stack.none { it.blurBehind }) clearBlur()
    }

    /** #260: размытие экрана под слоем (API 31+); оверлеи в корне не размываются. */
    private fun applyBlur(except: View) {
        if (android.os.Build.VERSION.SDK_INT < 31 || blurred.isNotEmpty()) return
        // Слой оверлеев — сосед контента экрана: размываем соседей слоя в его родителе.
        val parent = root.parent as? ViewGroup ?: return
        for (i in 0 until parent.childCount) {
            val c = parent.getChildAt(i)
            if (c === root || c === except) continue
            c.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(24f, 24f, android.graphics.Shader.TileMode.CLAMP))
            blurred += c
        }
    }

    private fun clearBlur() {
        if (android.os.Build.VERSION.SDK_INT >= 31) blurred.forEach { it.setRenderEffect(null) }
        blurred.clear()
    }

    fun handleBack(): Boolean {
        val top = stack.lastOrNull() ?: return false
        if (top.cancelable) top.dismiss()
        return true
    }

    fun dismissAll() = stack.toList().forEach { it.dismiss(animate = false) }
}

/** Слой: затемнение + содержимое. Тап по затемнению закрывает, если [cancelable]. */
abstract class Overlay(val context: Context) {
    lateinit var host: OverlayHost
    open val cancelable: Boolean = true
    var onDismiss: (() -> Unit)? = null
    private var dismissed = false

    protected open val scrimStrong: Boolean = false

    /** #260: размывать экран под слоем (RenderEffect на API 31+). */
    open val blurBehind: Boolean = false

    val view: FrameLayout by lazy {
        FrameLayout(context).apply {
            themed { p -> setBackgroundColor(if (scrimStrong) p.scrimStrong else p.scrim) }
            isClickable = true
            setOnClickListener { if (cancelable) dismiss() }
            val c = buildContent()
            c.isClickable = true
            addView(c, contentParams())
        }
    }

    protected abstract fun buildContent(): View
    protected open fun contentParams(): FrameLayout.LayoutParams = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER)

    open fun animateIn() {
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(150).start()
    }

    open fun animateOut(end: () -> Unit) {
        view.animate().alpha(0f).setDuration(120).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { end() }
        }).start()
    }

    fun dismiss(animate: Boolean = true) {
        if (dismissed) return
        dismissed = true
        hideKeyboard(view)
        val finish: () -> Unit = { host.remove(this); onDismiss?.invoke() }
        if (animate) animateOut(finish) else finish()
    }
}

fun hideKeyboard(v: View) {
    (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
}

fun showKeyboard(v: View) {
    v.requestFocus()
    v.post { (v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, InputMethodManager.SHOW_IMPLICIT) }
}

// ---------- Нижний лист ----------

/** Пункт меню (лист, контекстное меню). */
data class MenuItem(
    val title: CharSequence,
    val icon: Int = 0,
    val danger: Boolean = false,
    val checked: Boolean? = null,
    val action: () -> Unit,
)

/** Нижний лист: ручка, скругление 28 сверху, пункты 52 dp (макет: меню чата). */
@SuppressLint("ViewConstructor")
open class Sheet(context: Context, private val title: CharSequence? = null, private val items: List<MenuItem> = emptyList()) : Overlay(context) {
    protected open fun buildBody(column: LinearLayout) {
        for (item in items) column.addView(menuRow(context, item, 52.dp, 22.dp, Type.Body) { dismiss(); item.action() })
    }

    override fun buildContent(): View {
        val scroll = ScrollView(context)
        val col = context.vbox {
            pad(0, 10.dp, 0, 16.dp)
            themed { p -> background = roundRect(p.bg, floatArrayOf(28f.dp, 28f.dp, 28f.dp, 28f.dp, 0f, 0f, 0f, 0f)) }
            add(View(context), 36.dp, 4.dp) {
                layoutGravity = Gravity.CENTER_HORIZONTAL
                themed { p -> background = roundRect(p.handle, 2f.dp) }
                margins(bottom = 10.dp)
            }
            if (title != null) text(title, Type.Section, MATCH) {
                color { it.muted }
                pad(22.dp, 6.dp, 22.dp, 10.dp)
            }
        }
        buildBody(col)
        scroll.addView(col)
        scroll.insetsPadding(bottom = true)
        // #307: свайп вниз закрывает лист (если содержимое под пальцем у верха).
        return SheetDragFrame(context) { dismiss() }.apply { addView(scroll, FrameLayout.LayoutParams(MATCH, WRAP)) }
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
        if (context.resources.configuration.smallestScreenWidthDp >= 600) { width = 480.dp; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
    }

    override fun animateIn() {
        val c = view.getChildAt(0)
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(180).start()
        c.translationY = 400f.dp
        c.animate().translationY(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
    }

    override fun animateOut(end: () -> Unit) {
        val c = view.getChildAt(0)
        c.animate().translationY(c.height.toFloat()).setDuration(180).start()
        view.animate().alpha(0f).setDuration(180).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { end() }
        }).start()
    }
}

/** Строка меню: иконка + текст (+ галочка). */
fun menuRow(context: Context, item: MenuItem, height: Int, iconSize: Int, t: Type, onClick: () -> Unit): View = context.hbox {
    minimumHeight = height
    pad(22.dp, 0, 22.dp, 0)
    val role: (Palette) -> Int = { if (item.danger) it.danger else it.text }
    if (item.icon != 0) {
        icon(item.icon, iconSize, role)
        gap(18.dp)
    }
    text(item.title, t) { color(role); weight = 1f }
    if (item.checked == true) icon(ru.spiritus.android.R.drawable.ic_check, 20.dp, { it.accent })
    clickable { onClick() }
}

// ---------- Диалог ----------

/**
 * Диалог в палитре приложения: заголовок, текст или своё содержимое, кнопки справа.
 * Кнопка закрывает диалог, если её действие вернуло true (по умолчанию — всегда).
 */
@SuppressLint("ViewConstructor")
class Dialog(
    context: Context,
    private val title: CharSequence?,
    private val message: CharSequence? = null,
    private val body: (LinearLayout.() -> Unit)? = null,
    private val buttons: List<Pair<CharSequence, () -> Boolean>> = emptyList(),
    private val dangerIndex: Int = -1,
    override val cancelable: Boolean = true,
    private val scrollMessage: Boolean = false,
) : Overlay(context) {
    override val scrimStrong get() = true

    override fun buildContent(): View = ScrollView(context).apply {
        isFillViewport = false
        addView(context.vbox {
            pad(24.dp, 22.dp, 24.dp, 12.dp)
            themed { p -> background = roundRect(p.bg, 28f.dp) }
            if (title != null) text(title, Type.Dialog, MATCH) { margins(bottom = 12.dp) }
            if (message != null && scrollMessage) {
                // Длинный текст (список изменений) прокручивается сам, окно не растёт и кнопки остаются на виду (#535)
                val maxH = (context.resources.displayMetrics.heightPixels * 0.45f).toInt()
                val sv = object : ScrollView(context) {
                    override fun onMeasure(w: Int, h: Int) =
                        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
                }
                sv.addView(context.vbox {
                    text(message, Type.Preview, MATCH) {
                        color { it.muted }
                        setLineSpacing(0f, 1.15f)
                    }
                })
                addView(sv, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 8.dp })
            } else if (message != null) text(message, Type.Preview, MATCH) {
                color { it.muted }
                setLineSpacing(0f, 1.15f)
                margins(bottom = 8.dp)
            }
            body?.invoke(this)
            if (buttons.isNotEmpty()) hbox {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                margins(top = 8.dp)
                buttons.forEachIndexed { i, (label, action) ->
                    text(label, Type.Tab) {
                        color { if (i == dangerIndex) it.danger else it.link }
                        pad(14.dp, 12.dp)
                        clickable(20f.dp) { if (action()) dismiss() }
                    }
                }
            }
        })
    }

    override fun contentParams() = FrameLayout.LayoutParams(
        (context.resources.displayMetrics.widthPixels - 48.dp).coerceAtMost(420.dp), WRAP, Gravity.CENTER,
    )
}

/** Подтверждение: «Отмена» + действие. */
fun OverlayHost.confirm(context: Context, title: CharSequence, message: CharSequence?, confirm: CharSequence, danger: Boolean = false, onConfirm: () -> Unit) =
    show(Dialog(context, title, message, buttons = listOf(
        context.getString(ru.spiritus.android.R.string.common_cancel) to { true },
        confirm to { onConfirm(); true },
    ), dangerIndex = if (danger) 1 else -1))

/** Выбор одного варианта из списка. */
fun OverlayHost.choose(context: Context, title: CharSequence, options: List<CharSequence>, selected: Int, onPick: (Int) -> Unit) {
    lateinit var d: Dialog
    d = Dialog(context, title, body = {
        options.forEachIndexed { i, label ->
            hbox {
                minimumHeight = 48.dp
                add(android.widget.RadioButton(context).apply {
                    isChecked = i == selected
                    isClickable = false
                    themed { p -> buttonTintList = android.content.res.ColorStateList.valueOf(p.accent) }
                }, WRAP, WRAP)
                text(label, Type.Body) { weight = 1f; pad(8.dp, 0, 0, 0) }
                clickable(12f.dp) { d.dismiss(); onPick(i) }
            }
        }
    }, buttons = listOf(context.getString(ru.spiritus.android.R.string.common_cancel) to { true }))
    show(d)
}

/** Ввод строки. [onDone] вернул false — диалог не закрывается (ошибка проверки). */
fun OverlayHost.prompt(
    context: Context, title: CharSequence, initial: String = "", hint: CharSequence? = null,
    confirm: CharSequence, inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
    onDone: (String) -> Boolean,
) {
    lateinit var field: EditText
    show(Dialog(context, title, body = {
        field = add(textField(context, hint), MATCH, WRAP) { setText(initial); setSelection(initial.length); this.inputType = inputType }
        field.post { showKeyboard(field) }
    }, buttons = listOf(
        context.getString(ru.spiritus.android.R.string.common_cancel) to { true },
        confirm to { onDone(field.text.toString()) },
    )))
}

/** Поле ввода в стиле макета: «таблетка» 48 dp с фоном [Palette.surf]. */
/** EditText, который сообщает, что окно скрылось (сворачивание приложения) — нужно для сброса «показать пароль». */
private class KitEditText(context: Context) : EditText(context) {
    var onHidden: (() -> Unit)? = null
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) onHidden?.invoke()
    }
}

/**
 * Поле ввода. `password = true` (#583): скрытый ввод, справа глазок «показать/скрыть» (курсор и выделение
 * сохраняются), при сворачивании пароль снова скрывается; подсказка автозаполнения — `password`.
 * Подсказки логина/нового пароля ставятся снаружи через [setAutofillHints].
 */
fun textField(context: Context, hint: CharSequence?, pill: Boolean = true, password: Boolean = false): EditText = KitEditText(context).apply {
    this.hint = hint
    if (password) setupPasswordToggle(this)
    type(Type.Body)
    background = null
    minHeight = 48.dp
    pad(20.dp, 0, 20.dp, 0)
    gravity = Gravity.CENTER_VERTICAL or Gravity.START
    themed { p ->
        setTextColor(p.text)
        setHintTextColor(p.muted)
        highlightColor = withAlpha(p.accent, 0.3f)
        background = if (pill) roundRect(p.surf, 24f.dp) else null
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            textCursorDrawable = roundRect(p.accent, 1f.dp).apply { setSize(2.dp, 0) }
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
private fun setupPasswordToggle(field: KitEditText) = field.run {
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
    setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
    var shown = false
    fun apply() {
        val s = selectionStart; val e = selectionEnd
        transformationMethod = if (shown) null else android.text.method.PasswordTransformationMethod.getInstance()
        if (s >= 0 && e >= 0) setSelection(s, e)
        val icon = androidx.core.content.ContextCompat.getDrawable(context, if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye)?.mutate()
        icon?.setTint(Theme.palette.muted)
        setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, icon, null)
        contentDescription = context.getString(if (shown) R.string.password_hide else R.string.password_show)
    }
    apply()
    themed { apply() }
    onHidden = { if (shown) { shown = false; apply() } }
    setOnTouchListener { v, ev ->
        val icon = compoundDrawablesRelative[2]
        val hit = icon != null && (if (layoutDirection == View.LAYOUT_DIRECTION_RTL) ev.x <= paddingStart + icon.intrinsicWidth + 12.dp
        else ev.x >= width - paddingEnd - icon.intrinsicWidth - 12.dp)
        if (hit && ev.actionMasked == android.view.MotionEvent.ACTION_UP) { shown = !shown; apply(); v.performClick() }
        hit
    }
}

/** Всплывающее меню возле точки (контекстные меню вне чата). */
@SuppressLint("ViewConstructor")
class PopupMenu(context: Context, private val anchorX: Int, private val anchorY: Int, private val items: List<MenuItem>) : Overlay(context) {
    override fun buildContent(): View = context.vbox {
        pad(0, 6.dp, 0, 6.dp)
        elevation = 8f.dp
        themed { p -> background = roundRect(p.bg, 16f.dp) }
        for (item in items) addView(menuRow(context, item, 46.dp, 21.dp, Type.Menu) { dismiss(); item.action() }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    override fun contentParams() = FrameLayout.LayoutParams(250.dp, WRAP).apply {
        val dm = context.resources.displayMetrics
        leftMargin = anchorX.coerceAtMost(dm.widthPixels - 250.dp - 12.dp).coerceAtLeast(12.dp)
        topMargin = anchorY.coerceAtMost(dm.heightPixels - (items.size * 46 + 24).dp - 24.dp).coerceAtLeast(24.dp)
    }

    override fun animateIn() {
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(120).start()
        val c = view.getChildAt(0)
        c.scaleX = 0.9f; c.scaleY = 0.9f
        c.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
    }
}

/** Индикатор загрузки по центру. */
fun Context.progress(): View = android.widget.ProgressBar(this).apply {
    isIndeterminate = true
    themed { p -> indeterminateTintList = android.content.res.ColorStateList.valueOf(p.accent) }
}

/** Пустое состояние / ошибка с кнопкой. */
fun Context.emptyState(text: CharSequence, action: CharSequence? = null, onAction: (() -> Unit)? = null): View = vbox {
    gravity = Gravity.CENTER
    pad(32.dp)
    text(text, Type.Body, MATCH) { gravity = Gravity.CENTER; color { it.muted } }
    if (action != null && onAction != null) text(action, Type.Tab) {
        layoutGravity = Gravity.CENTER_HORIZONTAL
        margins(top = 16.dp)
        pad(20.dp, 12.dp)
        themed { p -> setTextColor(p.onAccent); background = rippleBg(roundRect(p.accent, 24f.dp), 24f.dp, withAlpha(p.onAccent, 0.2f)) }
        isClickable = true
        setOnClickListener { onAction() }
    }
}

/** Кнопка-«таблетка» с заливкой акцентом. */
fun ViewGroup.button(label: CharSequence, filled: Boolean = true, onClick: () -> Unit): TextView = text(label, Type.Tab) {
    gravity = Gravity.CENTER
    minHeight = 48.dp
    pad(24.dp, 0)
    themed { p ->
        if (filled) {
            setTextColor(p.onAccent)
            background = rippleBg(roundRect(p.accent, 24f.dp), 24f.dp, withAlpha(p.onAccent, 0.2f))
        } else {
            setTextColor(p.link)
            background = rippleBg(roundRect(p.soft, 24f.dp), 24f.dp, p.ripple)
        }
    }
    isClickable = true
    setOnClickListener { onClick() }
}
