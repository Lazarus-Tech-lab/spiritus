package ru.spiritus.android.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.DiskImageCache
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.blend
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.typefaceFor
import ru.spiritus.android.ui.loadRemote

/** Цвета аватарок из макета #253; выбираются по хэшу id/имени. */
private val AVATAR_COLORS = intArrayOf(
    0xFF4A6FD4.toInt(), 0xFFC2506E.toInt(), 0xFF2F8A6B.toInt(), 0xFF8A5CC7.toInt(), 0xFF6B4A9E.toInt(),
    0xFFB86B1F.toInt(), 0xFFB94A4A.toInt(), 0xFF2B7FA8.toInt(), 0xFF5F6B7A.toInt(),
)

fun avatarColor(seed: String): Int {
    var h = 0
    for (ch in seed) h = h * 31 + ch.code
    return AVATAR_COLORS[kotlin.math.abs(h % AVATAR_COLORS.size)]
}

/** Цвет имени автора: на тёмном фоне осветлён — исходные оттенки рассчитаны под белый инициал. */
fun authorColor(seed: String, dark: Boolean): Int = avatarColor(seed).let { if (dark) blend(it, 0xFFFFFFFF.toInt(), 0.4f) else it }

/** С какого размера (dp) аватарка проигрывает анимацию. */
private const val ANIMATED_FROM = 90

/** Файл — GIF или анимированный WebP (признак ANIM в VP8X) по сигнатуре (#173). */
internal fun isAnimatedImage(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    if (String(bytes, 0, 3, Charsets.ISO_8859_1) == "GIF") return true
    if (String(bytes, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(bytes, 8, 4, Charsets.ISO_8859_1) != "WEBP") return false
    return String(bytes, 12, minOf(bytes.size - 12, 4096), Charsets.ISO_8859_1).contains("ANIM")
}

/** Цвет «Избранного» — фиксированный, как в макете. */
const val SAVED_AVATAR_COLOR = 0xFF4A6FD4.toInt()

/**
 * Аватар: цветной круг с инициалом, поверх — фото (если есть). [cornerRadius] < 0 — круг,
 * иначе скруглённый квадрат («Комментарии канала»). Точка «в сети» и бейдж — поверх, за краем.
 */
@SuppressLint("ViewConstructor")
class AvatarView(context: Context, val sizePx: Int) : FrameLayout(context) {
    private val circle = FrameLayout(context)
    private val initial: TextView = context.textView(null, Type.RowTitle) {
        gravity = Gravity.CENTER
        // Правилом, а не напрямую: textView() уже завёл правило цвета текста, и смена темы его вернула бы.
        themed { setTextColor(0xFFFFFFFF.toInt()) }
        typeface = typefaceFor(700)
    }
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val icon = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        visibility = View.GONE
    }
    private val dot = View(context).apply { visibility = View.GONE }
    val badge: TextView = context.textView(null, Type.Badge) {
        gravity = Gravity.CENTER
        minWidth = 20.dp
        setPadding(5.dp, 0, 5.dp, 0)
        visibility = View.GONE
        themed { p ->
            background = roundRect(p.brand, 10f.dp)
            setTextColor(p.onBrand)
        }
    }

    var cornerRadius: Float = -1f
        set(value) { field = value; circle.invalidateOutline() }

    private var color: Int = AVATAR_COLORS[0]

    init {
        clipChildren = false
        clipToPadding = false
        circle.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (cornerRadius < 0) outline.setOval(0, 0, view.width, view.height)
                else outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
            }
        }
        circle.clipToOutline = true
        circle.addView(initial, LayoutParams(MATCH, MATCH))
        circle.addView(icon, LayoutParams(MATCH, MATCH))
        circle.addView(image, LayoutParams(MATCH, MATCH))
        addView(circle, LayoutParams(MATCH, MATCH))
        addView(dot, LayoutParams(12.dp, 12.dp, Gravity.BOTTOM or Gravity.END))
        addView(badge, LayoutParams(WRAP, 20.dp, Gravity.TOP or Gravity.END).apply { topMargin = -4.dp; marginEnd = -4.dp })
        themed { p ->
            dot.background = android.graphics.drawable.LayerDrawable(arrayOf(oval(p.bg), oval(p.online))).apply {
                val inset = 2.dp
                setLayerInset(1, inset, inset, inset, inset)
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Инициал ~37% размера: 52 → 19 sp, 48 → 18, 112 → 44 (макет).
        initial.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, w * 0.37f)
        val d = (w * 0.23f).toInt().coerceAtLeast(10.dp)
        dot.layoutParams = (dot.layoutParams as LayoutParams).apply { width = d; height = d }
    }

    /** Цветной круг с инициалом [name] и, если есть, фото по [url]. */
    fun set(name: String, seed: String, url: String?, scope: CoroutineScope, authenticated: Boolean = false) {
        color = avatarColor(seed.ifBlank { name.ifBlank { "?" } })
        circle.background = if (cornerRadius < 0) oval(color) else roundRect(color, cornerRadius)
        icon.visibility = View.GONE
        initial.visibility = View.VISIBLE
        initial.text = name.trim().firstOrNull()?.uppercase() ?: "?"
        image.loadRemote(scope, url, authenticated, maxSide = sizePx) { bmp ->
            if (bmp != null && url != null && sizePx >= ANIMATED_FROM.dp && Build.VERSION.SDK_INT >= 28) scope.launch { animate(url) }
        }
    }

    /** Анимированная аватарка (GIF, WebP, #173) — только в крупных местах вроде профиля, не в списках. */
    @RequiresApi(28)
    private suspend fun animate(url: String) {
        val drawable = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = DiskImageCache.read(context, url)?.takeIf { isAnimatedImage(it) } ?: return@runCatching null
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
                    val side = maxOf(info.size.width, info.size.height)
                    if (side > sizePx) d.setTargetSize(info.size.width * sizePx / side, info.size.height * sizePx / side)
                } as? AnimatedImageDrawable
            }.getOrNull()
        } ?: return
        if (image.getTag(R.id.kit_image_path) != url) return
        image.setImageDrawable(drawable)
        drawable.start()
    }

    /** Значок вместо инициала («Избранное», «Комментарии канала»). */
    fun setIcon(iconRes: Int, bgColor: Int) {
        color = bgColor
        circle.background = if (cornerRadius < 0) oval(color) else roundRect(color, cornerRadius)
        initial.visibility = View.GONE
        image.setImageDrawable(null)
        image.setTag(R.id.kit_image_path, null)
        icon.setImageResource(iconRes)
        icon.visibility = View.VISIBLE
    }

    fun setOnline(online: Boolean) { dot.visibility = if (online) View.VISIBLE else View.GONE }

    fun setBadge(count: Int) {
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
        badge.text = if (count > 99) "99+" else count.toString()
    }
}
