package ru.spiritus.android.ui.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.core.ChatBackgroundSpec
import ru.spiritus.android.ui.Images
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * #318: фон чата — цвет, градиент или картинка, размытие и затемнение. null — фон темы ([fallbackColor]).
 * Используется в ленте чата и в превью экрана «Фон чата».
 */
class BackgroundView(context: Context) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val dimView = View(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var spec: ChatBackgroundSpec? = null
    private var loadedFor: String? = null
    private var source: Bitmap? = null
    private var job: Job? = null
    var fallbackColor: Int = 0xFFDDE3EC.toInt()
        set(v) { field = v; invalidate() }
    /** #401: наибольшая высота при текущей ширине — «полный» размер без клавиатуры (для режима fixed). */
    private var fullHeight = 0
    private val fixed get() = spec?.fixed == true

    init {
        setWillNotDraw(false)
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun bind(spec: ChatBackgroundSpec?, scope: CoroutineScope) {
        this.spec = spec
        dimView.setBackgroundColor(((spec?.dim ?: 0f).coerceIn(0f, 1f) * 0.75f * 255).roundToInt() shl 24)
        if (spec?.type == ChatBackgroundSpec.TYPE_IMAGE && spec.attachmentId != null) {
            image.visibility = View.VISIBLE
            if (loadedFor != spec.attachmentId) {
                loadedFor = spec.attachmentId
                image.setImageDrawable(null)
                source = null
                job?.cancel()
                job = scope.launch {
                    val bmp = Images.load(context, "/api/attachments/${spec.attachmentId}/content?variant=preview", true, null, maxSide = 1600)
                    if (loadedFor == spec.attachmentId) { source = bmp; applyBlur() }
                }
            } else applyBlur()
        } else {
            image.visibility = View.GONE
            image.setImageDrawable(null)
            loadedFor = null; source = null
        }
        paint.shader = null
        requestLayout()
        invalidate()
    }

    /** Предпросмотр своей картинки (ещё не загружена на сервер). */
    fun bindLocalImage(bitmap: Bitmap?, spec: ChatBackgroundSpec) {
        this.spec = spec
        loadedFor = "local"; source = bitmap
        image.visibility = View.VISIBLE
        dimView.setBackgroundColor((spec.dim.coerceIn(0f, 1f) * 0.75f * 255).roundToInt() shl 24)
        applyBlur()
        invalidate()
    }

    /** Размытие: Android 12+ — RenderEffect; раньше — уменьшение и растягивание картинки. */
    private fun applyBlur() {
        val bmp = source ?: return
        val blur = (spec?.blur ?: 0f).coerceIn(0f, 1f)
        if (Build.VERSION.SDK_INT >= 31) {
            image.setImageBitmap(bmp)
            image.setRenderEffect(if (blur > 0.01f) RenderEffect.createBlurEffect(blur * 60f, blur * 60f, Shader.TileMode.CLAMP) else null)
        } else if (blur > 0.01f) {
            val k = 1 + (blur * 24).roundToInt()
            CoroutineScope(Dispatchers.Main).launch {
                val small = withContext(Dispatchers.Default) {
                    runCatching { Bitmap.createScaledBitmap(bmp, max(1, bmp.width / k), max(1, bmp.height / k), true) }.getOrNull()
                }
                image.setImageBitmap(small ?: bmp)
            }
        } else image.setImageBitmap(bmp)
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec
        when (s?.type) {
            ChatBackgroundSpec.TYPE_GRADIENT -> {
                if (paint.shader == null && width > 0) {
                    val a = Math.toRadians(s.angle.toDouble())
                    // #401: в режиме fixed градиент считается по полной высоте и не «сжимается» с клавиатурой
                    val gh = if (s.fixed && fullHeight > 0) fullHeight else height
                    val cx = width / 2f; val cy = gh / 2f
                    val r = max(width, gh) / 2f
                    val dx = (cos(a) * r).toFloat(); val dy = (sin(a) * r).toFloat()
                    paint.shader = LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, s.colorInt(), s.color2Int(), Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            ChatBackgroundSpec.TYPE_COLOR -> canvas.drawColor(s.colorInt())
            ChatBackgroundSpec.TYPE_IMAGE -> canvas.drawColor(0xFF000000.toInt())
            else -> canvas.drawColor(fallbackColor)
        }
    }

    private var fullWidth = -1

    /**
     * #401: «полная» высота — наибольшая при текущей ширине (смена ширины — поворот, планшет — начинает заново).
     * В режиме fixed картинка меряется на неё: FrameLayout кладёт её от верхнего края, а низ обрезается границами
     * View — при открытой клавиатуре фон не сжимается.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        fullHeight = if (w != fullWidth) h else max(fullHeight, h)
        fullWidth = w
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (fixed && fullHeight > measuredHeight) {
            image.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(fullHeight, MeasureSpec.EXACTLY))
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        paint.shader = null
    }
}
