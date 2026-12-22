@file:OptIn(ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.legacy.components.apiErrorText
import java.io.ByteArrayOutputStream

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
internal fun strokeInk(stroke: StickerStroke): Int =
    if (stroke.erase) 0xFFFFFFFF.toInt() else stroke.color

// ---------------- Чистая геометрия (тесты — StickerEditorLogicTest) ----------------

/** Размер картинки в кадре (сторона кадра = 1) при cover-вписывании и зуме zoom (1 — cover, меньше единицы — картинка меньше кадра). */
internal fun stickerCoverSize(imgW: Float, imgH: Float, zoom: Float): Pair<Float, Float> {
    if (imgW <= 0f || imgH <= 0f) return zoom to zoom
    val cover = maxOf(1f / imgW, 1f / imgH)
    return imgW * cover * zoom to imgH * cover * zoom
}

/** Зум от 0.2× (картинку можно уменьшить) до 6×; 1 — cover-вписывание. */
internal fun stickerZoom(raw: Float): Float = raw.coerceIn(0.2f, 6f)

/**
 * Панорама: при dst >= 1 кадр полностью закрыт картиной; при dst < 1 (уменьшенная картинка)
 * — двигаем внутри кадра, не вылезая за его границы.
 */
internal fun stickerClampPan(panX: Float, panY: Float, dstW: Float, dstH: Float): Pair<Float, Float> {
    val x = if (dstW >= 1f) panX.coerceIn(1f - dstW, 0f) else panX.coerceIn(0f, 1f - dstW)
    val y = if (dstH >= 1f) panY.coerceIn(1f - dstH, 0f) else panY.coerceIn(0f, 1f - dstH)
    return x to y
}

/** Индекс подписи под пальцем (ближайшая в пределах её размера) или null. */
internal fun stickerHitText(texts: List<StickerText>, x: Float, y: Float): Int? {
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
internal fun drawStickerContent(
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
internal fun exportSticker(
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
internal fun encodeStickerWebp(bitmap: Bitmap): ByteArray =
    ByteArrayOutputStream().use { out ->
        @Suppress("DEPRECATION") // WEBP_LOSSLESS/WEBP_LOSSY есть только с API 30, минимум — 26
        bitmap.compress(Bitmap.CompressFormat.WEBP, 90, out)
        out.toByteArray()
    }

/** Декодирует картинку с ограничением стороны (большие фото не нужны — стикер 512×512). */
internal fun decodeStickerSource(context: Context, uri: Uri): Bitmap? = try {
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

private val STICKER_TEXT_COLORS = listOf(
    0xFFFFFFFF.toInt(),
    0xFF161616.toInt(),
    0xFFE53935.toInt(),
    0xFFFFB300.toInt(),
    0xFF43A047.toInt(),
    0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(),
)

// ---------------- Экран ----------------

@Composable
fun StickerEditorScreen(
    vm: MainViewModel,
    packId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickError = stringResource(R.string.sticker_editor_pick_error)

    var source by remember { mutableStateOf<Bitmap?>(null) }
    var tool by remember { mutableStateOf(StickerEditorTool.MOVE) }
    // #169: эмодзи стикера — по нему в чате появляются подсказки стикеров.
    var stickerEmoji by remember { mutableStateOf("") }
    var zoom by remember { mutableStateOf(1f) }
    var panX by remember { mutableStateOf(0f) }
    var panY by remember { mutableStateOf(0f) }
    var content by remember { mutableStateOf(StickerContent()) }
    var history by remember { mutableStateOf<List<StickerContent>>(emptyList()) }
    var brush by remember { mutableStateOf(0.035f) }
    var textColor by remember { mutableStateOf(STICKER_TEXT_COLORS.first()) }
    var textSize by remember { mutableStateOf(0.12f) }
    var selectedText by remember { mutableStateOf<Int?>(null) }
    /** null — диалог закрыт; иначе текст для правки (пустая строка — новая подпись). */
    var textDialog by remember { mutableStateOf<String?>(null) }
    var editingText by remember { mutableStateOf<Int?>(null) }
    var decoding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    /**
     * Штрих, который рисуется прямо сейчас (пока палец на экране). Без него результат
     * появлялся только после отпускания — «не видно, что ты делаешь» (#13-фикс).
     */
    var liveStroke by remember { mutableStateOf<StickerStroke?>(null) }

    /**
     * GIF-анимация: байты исходного файла и времена кадров (#этап GIF-редактор).
     * Для анимации доступна только обрезка — инструменты рисования скрыты.
     */
    var gifBytes by remember { mutableStateOf<ByteArray?>(null) }
    // Видеостикер WebM: грузится как есть, сервер приводит к анимированному WebP 512 px ≤ 6 с.
    var webmBytes by remember { mutableStateOf<ByteArray?>(null) }
    var gifTimes by remember { mutableStateOf<List<Int>>(emptyList()) }

    fun commit(next: StickerContent) {
        history = (history + content).takeLast(40)
        content = next
    }

    fun undo() {
        val last = history.lastOrNull() ?: return
        content = last
        history = history.dropLast(1)
        selectedText = null
    }

    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            decoding = true
            scope.launch {
                // Сначала пробуем анимацию: GIF читаем целиком в байты — они нужны
                // и для превью первого кадра, и для экспорта.
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                val timeline = if (bytes != null) {
                    withContext(Dispatchers.Default) { scanGifTimeline(bytes) }
                } else {
                    null
                }
                val bitmap = withContext(Dispatchers.IO) {
                    if (timeline != null && bytes != null) {
                        renderGifFrame(bytes, timeline.timesMs.first())
                    } else {
                        decodeStickerSource(context, uri)
                    }
                }
                decoding = false
                if (bitmap == null) {
                    errorText = pickError
                } else {
                    source = bitmap
                    gifBytes = if (timeline != null) bytes else null
                    webmBytes = null
                    gifTimes = timeline?.timesMs ?: emptyList()
                    content = StickerContent()
                    history = emptyList()
                    zoom = 1f
                    panX = 0f
                    panY = 0f
                    selectedText = null
                    // Анимация — только обрезка: рисование и подписи к GIF не применяются.
                    tool = StickerEditorTool.MOVE
                    errorText = null
                }
            }
        }
    }

    val webmLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            decoding = true
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                }
                val isWebm = bytes != null && bytes.size >= 4 && bytes[0] == 0x1A.toByte() &&
                    bytes[1] == 0x45.toByte() && bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
                // Превью — первый кадр (альфу MediaMetadataRetriever не отдаёт — фон будет непрозрачным).
                val frame = if (isWebm) withContext(Dispatchers.IO) {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(context, uri)
                        r.getFrameAtTime(0)
                    } catch (e: Exception) {
                        null
                    } finally {
                        runCatching { r.release() }
                    }
                } else null
                decoding = false
                if (!isWebm) {
                    errorText = pickError
                } else {
                    webmBytes = bytes
                    gifBytes = null
                    gifTimes = emptyList()
                    source = frame ?: android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
                    content = StickerContent()
                    history = emptyList()
                    zoom = 1f; panX = 0f; panY = 0f
                    selectedText = null
                    tool = StickerEditorTool.MOVE
                    errorText = null
                }
            }
        }
    }

    fun save() {
        val bitmap = source ?: return
        busy = true
        errorText = null
        scope.launch {
            try {
                val gif = gifBytes
                val webm = webmBytes
                if (webm != null) {
                    vm.api.addStickerBytes(packId, webm, "sticker.webm", "video/webm", stickerEmoji)
                } else if (gif != null) {
                    val bytes = withContext(Dispatchers.Default) {
                        exportStickerGif(gif, gifTimes, zoom, panX, panY)
                    } ?: run {
                        errorText = pickError
                        return@launch
                    }
                    vm.api.addStickerBytes(packId, bytes, "sticker.gif", "image/gif", stickerEmoji)
                } else {
                    val bytes = withContext(Dispatchers.Default) {
                        val exported = exportSticker(bitmap, zoom, panX, panY, content)
                        val out = encodeStickerWebp(exported)
                        exported.recycle()
                        out
                    }
                    vm.api.addStickerBytes(packId, bytes, "sticker.webp", "image/webp", stickerEmoji)
                }
                vm.notifyStickerPacksChanged()
                onBack()
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                busy = false
            }
        }
    }

    val src = source

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sticker_editor_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            OutlinedButton(
                onClick = { pickLauncher.launch("image/*") },
                enabled = !busy && !decoding,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(
                    stringResource(
                        if (src == null) R.string.sticker_editor_pick else R.string.sticker_editor_change
                    )
                )
            }
            // Видеостикер: WebM (например, из Telegram) — без редактирования, обрезку делает сервер.
            OutlinedButton(
                onClick = { webmLauncher.launch("video/webm") },
                enabled = !busy && !decoding,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(stringResource(R.string.sticker_editor_pick_webm))
            }
            if (webmBytes != null) {
                Text(
                    stringResource(R.string.sticker_editor_webm_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (src == null) {
                    Text(
                        stringResource(R.string.sticker_editor_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                } else {
                    androidx.compose.foundation.Canvas(
                        Modifier
                            .fillMaxSize()
                            // Слой вне экрана: стирающий штрих (DST_OUT) вырезает прозрачность
                            // только в содержимом холста, а не в фоне превью.
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .pointerInput(src, tool) {
                                if (tool == StickerEditorTool.MOVE) {
                                    detectTransformGestures { _, pan, zoomChange, _ ->
                                        val newZoom = stickerZoom(zoom * zoomChange)
                                        val dst = stickerCoverSize(
                                            src.width.toFloat(), src.height.toFloat(), newZoom
                                        )
                                        zoom = newZoom
                                        val (nx, ny) = stickerClampPan(
                                            panX + pan.x / size.width,
                                            panY + pan.y / size.height,
                                            dst.first, dst.second
                                        )
                                        panX = nx
                                        panY = ny
                                    }
                                }
                            }
                            .pointerInput(src, tool) {
                                when (tool) {
                                    StickerEditorTool.ERASE, StickerEditorTool.DRAW -> {
                                        var points: MutableList<Float>? = null
                                        // Публикует текущее состояние штриха в liveStroke —
                                        // холст перерисовывается на каждом движении пальца.
                                        val publish: (MutableList<Float>) -> Unit = { p ->
                                            liveStroke = StickerStroke(
                                                points = p.toList(),
                                                width = brush,
                                                erase = tool == StickerEditorTool.ERASE,
                                                color = if (tool == StickerEditorTool.ERASE) 0xFFFFFFFF.toInt() else textColor,
                                            )
                                        }
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                points = mutableListOf(
                                                    offset.x / size.width,
                                                    offset.y / size.height
                                                ).also(publish)
                                            },
                                            onDrag = { change, _ ->
                                                val p = points ?: return@detectDragGestures
                                                p += change.position.x / size.width
                                                p += change.position.y / size.height
                                                publish(p)
                                            },
                                            onDragEnd = {
                                                val p = points ?: return@detectDragGestures
                                                points = null
                                                liveStroke = null
                                                if (p.size >= 2) {
                                                    commit(
                                                        content.copy(
                                                            strokes = content.strokes + StickerStroke(
                                                                points = p.toList(),
                                                                width = brush,
                                                                erase = tool == StickerEditorTool.ERASE,
                                                                color = if (tool == StickerEditorTool.ERASE) 0xFFFFFFFF.toInt() else textColor,
                                                            )
                                                        )
                                                    )
                                                }
                                            },
                                            onDragCancel = {
                                                points = null
                                                liveStroke = null
                                            }
                                        )
                                    }
                                    StickerEditorTool.TEXT -> {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                val hit = stickerHitText(
                                                    content.texts,
                                                    offset.x / size.width,
                                                    offset.y / size.height
                                                )
                                                selectedText = hit
                                                if (hit != null) {
                                                    textSize = content.texts[hit].size
                                                    history = (history + content).takeLast(40)
                                                }
                                            },
                                            onDrag = { change, _ ->
                                                val i = selectedText ?: return@detectDragGestures
                                                val texts = content.texts
                                                if (i !in texts.indices) return@detectDragGestures
                                                val t = texts[i]
                                                val moved = t.copy(
                                                    x = (change.position.x / size.width).coerceIn(0f, 1f),
                                                    y = (change.position.y / size.height).coerceIn(0f, 1f),
                                                )
                                                content = content.copy(
                                                    texts = texts.toMutableList().also { it[i] = moved }
                                                )
                                            },
                                            onDragEnd = {},
                                            onDragCancel = {}
                                        )
                                    }
                                    StickerEditorTool.MOVE -> {}
                                }
                            }
                            .pointerInput(src, tool) {
                                // Тап по подписи выбирает её: без этого выделять можно было только
                                // перетаскиванием, а создать подпись было неоткуда (#13-фикс).
                                if (tool == StickerEditorTool.TEXT) {
                                    detectTapGestures { offset ->
                                        val hit = stickerHitText(
                                            content.texts,
                                            offset.x / size.width,
                                            offset.y / size.height
                                        )
                                        selectedText = hit
                                        if (hit != null) textSize = content.texts[hit].size
                                    }
                                }
                            }
                    ) {
                        drawStickerContent(
                            drawContext.canvas.nativeCanvas,
                            size.width,
                            src,
                            zoom,
                            panX,
                            panY,
                            // Штрих, который рисуется сейчас, поверх уже зафиксированных:
                            // видно и ластик (DST_OUT с непрозрачной кистью), и краску.
                            liveStroke?.let { content.copy(strokes = content.strokes + it) } ?: content
                        )
                    }
                    if (decoding) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }
            }

            errorText?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Анимация (GIF) — только обрезка: инструменты рисования скрыты.
                val tools = if (gifBytes != null) {
                    listOf(StickerEditorTool.MOVE)
                } else {
                    StickerEditorTool.entries
                }
                tools.forEach { t ->
                    FilterChip(
                        selected = tool == t,
                        onClick = { tool = t; selectedText = null },
                        label = {
                            Text(
                                stringResource(
                                    when (t) {
                                        StickerEditorTool.MOVE -> R.string.sticker_editor_tool_move
                                        StickerEditorTool.ERASE -> R.string.sticker_editor_tool_erase
                                        StickerEditorTool.DRAW -> R.string.sticker_editor_tool_draw
                                        StickerEditorTool.TEXT -> R.string.sticker_editor_tool_text
                                    }
                                )
                            )
                        }
                    )
                }
            }

            when (tool) {
                StickerEditorTool.ERASE, StickerEditorTool.DRAW -> {
                    Text(
                        stringResource(R.string.sticker_editor_brush_size),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Slider(
                        value = brush,
                        onValueChange = { brush = it },
                        valueRange = 0.01f..0.12f
                    )
                }
                StickerEditorTool.TEXT -> {
                    // Создание подписи: раньше кнопки не было — добавить текст было неоткуда (#13-фикс).
                    OutlinedButton(
                        onClick = { textDialog = ""; editingText = null },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) { Text(stringResource(R.string.sticker_editor_text_add)) }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        STICKER_TEXT_COLORS.forEach { c ->
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .then(
                                        if (textColor == c) Modifier.background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                            CircleShape
                                        ) else Modifier
                                    )
                                    .clickable {
                                        textColor = c
                                        // выбранную подпись перекрашиваем сразу, с откатом по «Отменить»
                                        val idx = selectedText
                                        val texts = content.texts
                                        if (idx != null && idx in texts.indices) {
                                            commit(
                                                content.copy(
                                                    texts = texts.toMutableList().also {
                                                        it[idx] = it[idx].copy(color = c)
                                                    }
                                                )
                                            )
                                            selectedText = idx
                                        }
                                    }
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.sticker_editor_text_size),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Slider(
                        value = textSize,
                        onValueChange = { textSize = it },
                        onValueChangeFinished = {
                            // Размер применяется к выбранной подписи (как цвет) — с откатом по «Отменить».
                            val idx = selectedText
                            val texts = content.texts
                            if (idx != null && idx in texts.indices && texts[idx].size != textSize) {
                                commit(
                                    content.copy(
                                        texts = texts.toMutableList().also { it[idx] = it[idx].copy(size = textSize) }
                                    )
                                )
                                selectedText = idx
                            }
                        },
                        valueRange = 0.04f..0.35f
                    )
                    selectedText?.let { idx ->
                        val t = content.texts.getOrNull(idx)
                        if (t != null) {
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = {
                                    textDialog = t.text
                                    editingText = idx
                                }) { Text(stringResource(R.string.sticker_editor_text_edit)) }
                                OutlinedButton(onClick = {
                                    commit(content.copy(texts = content.texts.filterIndexed { i, _ -> i != idx }))
                                    selectedText = null
                                }) { Text(stringResource(R.string.sticker_editor_text_delete)) }
                            }
                        }
                    }
                }
                StickerEditorTool.MOVE -> {}
            }

            Text(
                stringResource(
                    when (tool) {
                        StickerEditorTool.MOVE -> R.string.sticker_editor_hint_move
                        StickerEditorTool.ERASE -> R.string.sticker_editor_hint_erase
                        StickerEditorTool.DRAW -> R.string.sticker_editor_hint_draw
                        StickerEditorTool.TEXT -> R.string.sticker_editor_hint_text
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )

            Spacer(Modifier.height(16.dp))

            Row(
                Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { undo() },
                    enabled = history.isNotEmpty() && !busy
                ) {
                    Icon(Icons.Filled.Undo, contentDescription = stringResource(R.string.sticker_editor_undo))
                }
                OutlinedTextField(
                    value = stickerEmoji,
                    onValueChange = { stickerEmoji = it.take(8) },
                    placeholder = { Text("😀") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.width(88.dp)
                )
                Button(
                    onClick = { save() },
                    enabled = src != null && !busy && !decoding,
                    modifier = Modifier.weight(1f)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(
                        stringResource(
                            if (busy) R.string.sticker_editor_saving else R.string.sticker_editor_save
                        )
                    )
                }
            }
        }
    }

    textDialog?.let { initial ->
        StickerTextDialog(
            initial = initial,
            color = textColor,
            onColorChange = { textColor = it },
            onDismiss = { textDialog = null; editingText = null },
            onConfirm = { value ->
                val trimmed = value.trim()
                val editIdx = editingText
                textDialog = null
                editingText = null
                if (trimmed.isEmpty()) return@StickerTextDialog
                if (editIdx == null) {
                    val newIdx = content.texts.size
                    commit(
                        content.copy(
                            texts = content.texts + StickerText(
                                text = trimmed, x = 0.5f, y = 0.5f, size = textSize, color = textColor
                            )
                        )
                    )
                    selectedText = newIdx
                } else {
                    val texts = content.texts
                    if (editIdx in texts.indices) {
                        commit(
                            content.copy(
                                texts = texts.toMutableList().also {
                                    it[editIdx] = it[editIdx].copy(text = trimmed, color = textColor)
                                }
                            )
                        )
                        selectedText = editIdx
                    }
                }
            }
        )
    }
}

@Composable
private fun StickerTextDialog(
    initial: String,
    color: Int,
    onColorChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sticker_editor_add_text)) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    placeholder = { Text(stringResource(R.string.sticker_editor_text_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 1,
                    maxLines = 3
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    STICKER_TEXT_COLORS.forEach { c ->
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .then(
                                    if (color == c) Modifier.background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                        CircleShape
                                    ) else Modifier
                                )
                                .clickable { onColorChange(c) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.isNotBlank()
            ) { Text(stringResource(R.string.common_done)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}
