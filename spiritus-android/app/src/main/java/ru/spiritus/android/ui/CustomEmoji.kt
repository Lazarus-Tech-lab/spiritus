package ru.spiritus.android.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.Spannable
import android.text.style.ReplacementSpan
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #319: свои смайлики в тексте. Токен `<:😀:packId:stickerId>` — в тексте сообщения; клиент, который не умеет,
 * показывает его запасным эмодзи ([fallback]). На экране токен закрывает [CustomEmojiSpan] — картинка размером
 * с шрифт (анимированные анимируются); сам текст токена остаётся, поэтому копирование и отправка его не ломают.
 */
object CustomEmoji {
    private const val UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    val TOKEN = Regex("<:([^:<>\\s]{1,16}):($UUID):($UUID)>")

    data class Token(val start: Int, val end: Int, val emoji: String, val packId: String, val stickerId: String)

    fun token(emoji: String, packId: String, stickerId: String) = "<:${emoji.ifBlank { "🙂" }}:$packId:$stickerId>"

    fun find(text: CharSequence): List<Token> = TOKEN.findAll(text).map {
        Token(it.range.first, it.range.last + 1, it.groupValues[1], it.groupValues[2], it.groupValues[3])
    }.toList()

    /** Текст без токенов — для превью, уведомлений и цитат: токен → его эмодзи. */
    fun fallback(text: String): String = TOKEN.replace(text) { it.groupValues[1] }

    /** Есть ли в тексте токены. */
    fun has(text: CharSequence?) = text != null && text.contains("<:") && TOKEN.containsMatchIn(text)

    /** Разметить токены в [text] span'ами для [view] (уже размеченные не трогает). */
    fun apply(view: TextView, text: Spannable, sizePx: Int) {
        val existing = text.getSpans(0, text.length, CustomEmojiSpan::class.java).map { text.getSpanStart(it) to text.getSpanEnd(it) }.toSet()
        for (t in find(text)) {
            if ((t.start to t.end) in existing) continue
            text.setSpan(CustomEmojiSpan(view, t.packId, t.stickerId, t.emoji, sizePx), t.start, t.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    // ---------- загрузка картинок (кэш в памяти на процесс) ----------

    private val cache = HashMap<String, Drawable.ConstantState?>()
    private val animated = HashMap<String, java.io.File>()
    private val loading = HashMap<String, MutableList<() -> Unit>>()
    private val scope: CoroutineScope = MainScope()

    /** Картинка смайлика; null — ещё грузится (по готовности вызовется [onReady]). Анимированные — новый экземпляр. */
    fun drawable(context: Context, packId: String, stickerId: String, onReady: () -> Unit): Drawable? {
        animated[stickerId]?.let { f -> return decodeAnimatedSticker(f) }
        cache[stickerId]?.let { return it.newDrawable(context.resources) }
        if (cache.containsKey(stickerId)) return null // не удалось загрузить
        val waiting = loading[stickerId]
        if (waiting != null) { waiting += onReady; return null }
        loading[stickerId] = mutableListOf(onReady)
        val api = (context.applicationContext as? ru.spiritus.android.SpiritusApp)?.container?.api
        scope.launch {
            val file = runCatching {
                withContext(Dispatchers.IO) { AttachmentCache.obtain(context, "sticker2_$stickerId") { dest -> api?.downloadStickerTo(packId, stickerId, dest) } }
            }.getOrNull()
            if (file != null && withContext(Dispatchers.IO) { stickerFileIsAnimated(file) }) animated[stickerId] = file
            else cache[stickerId] = file?.let { f -> withContext(Dispatchers.IO) { decodeStickerBitmap(f) } }?.let { BitmapDrawable(context.resources, it).constantState }
            loading.remove(stickerId)?.forEach { it() }
        }
        return null
    }
}

/**
 * #319: смайлик поверх текста токена: квадрат высотой [sizePx] по базовой линии; пока грузится — запасной эмодзи.
 * Анимированный — перерисовывает [view] по кадрам.
 */
class CustomEmojiSpan(
    private val view: TextView,
    val packId: String,
    val stickerId: String,
    private val emoji: String,
    private val sizePx: Int,
) : ReplacementSpan() {
    private var drawable: Drawable? = null
    private var requested = false

    private val callback = object : Drawable.Callback {
        override fun invalidateDrawable(who: Drawable) = view.invalidate()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { view.postDelayed(what, `when` - SystemClock.uptimeMillis()) }
        override fun unscheduleDrawable(who: Drawable, what: Runnable) { view.removeCallbacks(what) }
    }

    private fun ensure(): Drawable? {
        if (drawable == null && !requested) {
            requested = true
            drawable = CustomEmoji.drawable(view.context, packId, stickerId) { requested = false; view.invalidate() }
            drawable?.let { d -> d.callback = callback; (d as? Animatable)?.start() }
        }
        return drawable
    }

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) {
            val pfm = paint.fontMetricsInt
            fm.ascent = pfm.ascent; fm.descent = pfm.descent; fm.top = pfm.top; fm.bottom = pfm.bottom
        }
        return sizePx + sizePx / 8
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val d = ensure()
        val pad = sizePx / 16
        if (d == null) {
            canvas.drawText(emoji, x + pad, y.toFloat(), paint)
            return
        }
        val fm = paint.fontMetricsInt
        val t = y + fm.descent - sizePx
        d.setBounds((x + pad).toInt(), t, (x + pad).toInt() + sizePx, t + sizePx)
        d.draw(canvas)
    }
}
