package ru.spiritus.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import java.io.ByteArrayOutputStream
import ru.spiritus.android.R

// ---------------- Модель (#13: редактор стикера) ----------------

/** Инструменты редактора. MOVE = обрезка (панорама и масштаб внутри квадрата-кадра). */
enum class StickerEditorTool { MOVE, ERASE, DRAW, TEXT }

/**
 * Штрих в нормированных координатах: точки — пары x,y в долях стороны квадрата-кадра,
 * width — тоже доля стороны. Так превью и экспорт в 512×512 дают одинаковый результат.
 */
data class StickerStroke(
    val points: List<Float>,
    val width: Float,
    val erase: Boolean,
    val color: Int,
)

/** Подпись: центр (x,y), высота строки size — в долях стороны кадра. */
data class StickerText(
    val text: String,
    val x: Float,
    val y: Float,
    val size: Float,
    val color: Int,
)

data class StickerContent(
    val strokes: List<StickerStroke> = emptyList(),
    val texts: List<StickerText> = emptyList(),
)

/**
 * Краска штриха. Ластик рисует непрозрачной: режим DST_OUT вырезает по альфе источника,
 * а при color = 0 (полностью прозрачный) вычитание даёт исходный пиксель — ластик ничего
 * не стирал (#13, фикс «не работает удаление фона»).
 */
fun strokeInk(stroke: StickerStroke): Int =
    if (stroke.erase) 0xFFFFFFFF.toInt() else stroke.color

// ---------------- Чистая геометрия (тесты — StickerEditorLogicTest) ----------------

/** Размер картинки в кадре (сторона кадра = 1) при cover-вписывании и зуме zoom (1 — cover, меньше единицы — картинка меньше кадра). */
fun stickerCoverSize(imgW: Float, imgH: Float, zoom: Float): Pair<Float, Float> {
    if (imgW <= 0f || imgH <= 0f) return zoom to zoom
    val cover = maxOf(1f / imgW, 1f / imgH)
    return imgW * cover * zoom to imgH * cover * zoom
}

/** Зум от 0.2× (картинку можно уменьшить) до 6×; 1 — cover-вписывание. */
fun stickerZoom(raw: Float): Float = raw.coerceIn(0.2f, 6f)

/**
 * Панорама: при dst >= 1 кадр полностью закрыт картиной; при dst < 1 (уменьшенная картинка)
 * — двигаем внутри кадра, не вылезая за его границы.
 */
fun stickerClampPan(panX: Float, panY: Float, dstW: Float, dstH: Float): Pair<Float, Float> {
    val x = if (dstW >= 1f) panX.coerceIn(1f - dstW, 0f) else panX.coerceIn(0f, 1f - dstW)
    val y = if (dstH >= 1f) panY.coerceIn(1f - dstH, 0f) else panY.coerceIn(0f, 1f - dstH)
    return x to y
}

/** Индекс подписи под пальцем (ближайшая в пределах её размера) или null. */
fun stickerHitText(texts: List<StickerText>, x: Float, y: Float): Int? {
    var best = -1
    var bestDist = Float.MAX_VALUE
    texts.forEachIndexed { i, t ->
        val r = maxOf(t.size, 0.08f)
        val dx = t.x - x
        val dy = t.y - y
        val d = dx * dx + dy * dy
        if (d <= r * r && d < bestDist) {
            best = i
            bestDist = d
        }
    }
    return best.takeIf { it >= 0 }
}

// ---------------- Рендер (общий для превью и экспорта) ----------------

/**
 * Рисует содержимое стикера в кадр стороны [viewPx]: картину с учётом обрезки, стирающие
 * штрихи (DST_OUT — прозрачность), обычные штрихи и подписи. Превью и экспорт — одна функция.
 */
fun drawStickerContent(
    canvas: Canvas,
    viewPx: Float,
    src: Bitmap,
    zoom: Float,
    panX: Float,
    panY: Float,
    content: StickerContent,
) {
    val (dstW, dstH) = stickerCoverSize(src.width.toFloat(), src.height.toFloat(), zoom)
    val left = panX * viewPx
    val top = panY * viewPx
    val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(src, null, RectF(left, top, left + dstW * viewPx, top + dstH * viewPx), bitmapPaint)

    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (stroke in content.strokes) {
        val w = stroke.width * viewPx
        strokePaint.strokeWidth = w
        strokePaint.color = strokeInk(stroke)
        strokePaint.xfermode = if (stroke.erase) PorterDuffXfermode(PorterDuff.Mode.DST_OUT) else null
        if (stroke.points.size == 2) {
            // один тап — точка-кисть
            strokePaint.style = Paint.Style.FILL
            canvas.drawCircle(stroke.points[0] * viewPx, stroke.points[1] * viewPx, w / 2f, strokePaint)
            strokePaint.style = Paint.Style.STROKE
        } else {
            val path = Path()
            path.moveTo(stroke.points[0] * viewPx, stroke.points[1] * viewPx)
            var i = 2
            while (i + 1 < stroke.points.size) {
                path.lineTo(stroke.points[i] * viewPx, stroke.points[i + 1] * viewPx)
                i += 2
            }
            canvas.drawPath(path, strokePaint)
        }
    }
    strokePaint.xfermode = null

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    for (t in content.texts) {
        textPaint.color = t.color
        textPaint.textSize = t.size * viewPx
        val lines = t.text.split('\n')
        val fm = textPaint.fontMetrics
        val lineH = (fm.descent - fm.ascent) * 1.15f
        val cx = t.x * viewPx
        val firstY = t.y * viewPx - (lines.size - 1) * lineH / 2f
        lines.forEachIndexed { i, line ->
            canvas.drawText(line, cx, firstY + i * lineH + (fm.ascent + fm.descent) / 2f, textPaint)
        }
    }
}

/** Экспорт в квадрат [outSize]×[outSize] с прозрачностью. */
fun exportSticker(
    src: Bitmap,
    zoom: Float,
    panX: Float,
    panY: Float,
    content: StickerContent,
    outSize: Int = 512,
): Bitmap {
    val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
    out.eraseColor(android.graphics.Color.TRANSPARENT)
    drawStickerContent(Canvas(out), outSize.toFloat(), src, zoom, panX, panY, content)
    return out
}

/** WebP с альфой — формат, который принимает бэкенд (#13). */
fun encodeStickerWebp(bitmap: Bitmap): ByteArray =
    ByteArrayOutputStream().use { out ->
        @Suppress("DEPRECATION") // WEBP_LOSSLESS/WEBP_LOSSY есть только с API 30, минимум — 26
        bitmap.compress(Bitmap.CompressFormat.WEBP, 90, out)
        out.toByteArray()
    }

/** Декодирует картинку с ограничением стороны (большие фото не нужны — стикер 512×512). */
fun decodeStickerSource(context: Context, uri: Uri): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val max = maxOf(bounds.outWidth, bounds.outHeight)
    if (max <= 0) {
        null
    } else {
        var sample = 1
        while (max / sample > 2048) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
} catch (e: Exception) {
    null
}

val STICKER_TEXT_COLORS = listOf(
    0xFFFFFFFF.toInt(),
    0xFF161616.toInt(),
    0xFFE53935.toInt(),
    0xFFFFB300.toInt(),
    0xFF43A047.toInt(),
    0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(),
)

// ---------------- Метаданные смайлика (#481) ----------------

/** Сторона смайлика (EMOJI-пак) на сервере и в экспорте редактора. */
const val EMOJI_EXPORT_SIZE = 160
const val STICKER_EXPORT_SIZE = 512

private val STICKER_NAME_REGEX = Regex("^[A-Za-zА-Яа-яЁё0-9_]{2,32}$")
private const val EMOJI_MAX_LEN = 32
private const val META_MAX_ITEMS = 20

/** Имя смайлика/ключевое слово: 2-32 символа, буквы, цифры, «_» (как NAME_PATTERN на бэке). */
fun isValidStickerName(name: String): Boolean = STICKER_NAME_REGEX.matches(name.trim())

/** Добавляет эмодзи в конец; пустое, длиннее 32, дубль и 21-е игнорируются. */
fun addEmojiItem(list: List<String>, raw: String): List<String> {
    val e = raw.trim()
    if (e.isEmpty() || e.length > EMOJI_MAX_LEN || e in list || list.size >= META_MAX_ITEMS) return list
    return list + e
}

/** Добавляет ключевое слово; невалидное, дубль (без регистра) и 21-е игнорируются. */
fun addKeywordItem(list: List<String>, raw: String): List<String> {
    val k = raw.trim()
    if (!isValidStickerName(k) || list.any { it.equals(k, ignoreCase = true) } || list.size >= META_MAX_ITEMS) return list
    return list + k
}

/** Сдвигает элемент на [delta] позиций (порядок эмодзи; первый — основной). */
fun <T> moveItem(list: List<T>, index: Int, delta: Int): List<T> {
    val to = index + delta
    if (index !in list.indices || to !in list.indices) return list
    val m = list.toMutableList()
    m.add(to, m.removeAt(index))
    return m
}

enum class EmojiMetaError { NAME, EMOJI }

/** Первая ошибка формы смайлика или null: имя обязательно и валидно, эмодзи — минимум одно. */
fun emojiMetaError(name: String, emojis: List<String>): EmojiMetaError? = when {
    !isValidStickerName(name) -> EmojiMetaError.NAME
    emojis.isEmpty() -> EmojiMetaError.EMOJI
    else -> null
}

// ---------------- Экран ----------------
