package ru.spiritus.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.PhotoEditLogic
import ru.spiritus.android.core.PhotoEditLogic.NRect
import java.io.File
import java.io.FileOutputStream

/** Штрих кисти: точки в долях текущего (повёрнутого) изображения, толщина — доля ширины. */
private data class EditStroke(val color: Color, val width: Float, val points: List<Offset>)

private enum class EditMode { CROP, DRAW }

private val brushColors = listOf(Color.White, Color.Black, Color(0xFFE53935), Color(0xFFFFC107), Color(0xFF43A047), Color(0xFF1E88E5))

private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap =
    if (degrees == 0f) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(degrees) }, true)

/** Загрузка с учётом EXIF-поворота (иначе после сохранения без EXIF снимок ляжет набок). */
private fun loadForEdit(context: android.content.Context, uri: Uri, maxSide: Int = 2560): Bitmap? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bmp = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val degrees = resolver.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    rotateBitmap(bmp, degrees)
}.getOrNull()

/**
 * #167: редактор фото перед отправкой — поворот на 90°, кадрирование (рамка с углами, сдвиг),
 * рисование кистью (6 цветов, отмена). «Готово» сохраняет JPEG в кэш и отдаёт его Uri;
 * исходный файл не меняется.
 */
@Composable
internal fun PhotoEditorDialog(uri: Uri, onDismiss: () -> Unit, onEdited: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var base by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    var crop by remember(uri) { mutableStateOf(PhotoEditLogic.FULL) }
    val strokes = remember(uri) { mutableStateListOf<EditStroke>() }
    var live by remember { mutableStateOf<EditStroke?>(null) }
    var mode by remember { mutableStateOf(EditMode.CROP) }
    var color by remember { mutableStateOf(brushColors[2]) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        base = withContext(Dispatchers.IO) { loadForEdit(context, uri) }
        if (base == null) failed = true
    }

    fun rotate() {
        val b = base ?: return
        base = rotateBitmap(b, 90f)
        crop = PhotoEditLogic.rotateRect(crop)
        val rotated = strokes.map { s ->
            s.copy(points = s.points.map { p -> PhotoEditLogic.rotatePoint(p.x, p.y).let { (x, y) -> Offset(x, y) } },
                // толщина — доля ширины, ширина поменялась местами с высотой
                width = s.width * b.width / b.height)
        }
        strokes.clear(); strokes.addAll(rotated)
    }

    fun save() {
        val b = base ?: return
        saving = true
        scope.launch {
            val out = withContext(Dispatchers.Default) {
                runCatching {
                    val canvasBmp = b.copy(Bitmap.Config.ARGB_8888, true)
                    val c = android.graphics.Canvas(canvasBmp)
                    for (s in strokes) {
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            this.color = s.color.toArgb()
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = s.width * b.width
                            strokeCap = android.graphics.Paint.Cap.ROUND
                            strokeJoin = android.graphics.Paint.Join.ROUND
                        }
                        val path = android.graphics.Path()
                        s.points.forEachIndexed { i, p ->
                            if (i == 0) path.moveTo(p.x * b.width, p.y * b.height) else path.lineTo(p.x * b.width, p.y * b.height)
                        }
                        if (s.points.size == 1) path.lineTo(s.points[0].x * b.width + 0.1f, s.points[0].y * b.height)
                        c.drawPath(path, paint)
                    }
                    val x = (crop.left * b.width).toInt().coerceIn(0, b.width - 1)
                    val y = (crop.top * b.height).toInt().coerceIn(0, b.height - 1)
                    val w = (crop.width * b.width).toInt().coerceIn(1, b.width - x)
                    val h = (crop.height * b.height).toInt().coerceIn(1, b.height - y)
                    val result = Bitmap.createBitmap(canvasBmp, x, y, w, h)
                    val file = File(context.cacheDir, "shared/${System.nanoTime()}/edited.jpg").apply { parentFile?.mkdirs() }
                    FileOutputStream(file).use { result.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    file
                }.getOrNull()
            }
            saving = false
            if (out != null) {
                onEdited(androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out))
            } else failed = true
        }
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.common_cancel), color = Color.White) }
                Box(Modifier.weight(1f))
                TextButton(onClick = { save() }, enabled = !saving && base != null) {
                    Text(stringResource(R.string.video_trim_apply), color = Color.White)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                val b = base
                when {
                    failed -> Text(stringResource(R.string.photo_edit_failed), color = Color.White)
                    b == null || saving -> CircularProgressIndicator(color = Color.White)
                    else -> {
                        val image = remember(b) { b.asImageBitmap() }
                        var area by remember { mutableStateOf(Size.Zero) }
                        // Прямоугольник изображения внутри холста (вписано по центру).
                        fun fit(): Pair<Offset, Size> {
                            val scale = minOf(area.width / b.width, area.height / b.height)
                            val sz = Size(b.width * scale, b.height * scale)
                            return Offset((area.width - sz.width) / 2, (area.height - sz.height) / 2) to sz
                        }
                        fun toNorm(p: Offset): Offset {
                            val (o, sz) = fit()
                            return Offset(((p.x - o.x) / sz.width), ((p.y - o.y) / sz.height))
                        }
                        val handleR = with(density) { 28.dp.toPx() }
                        Canvas(
                            Modifier.fillMaxSize()
                                .pointerInput(mode, b) {
                                    var corner: PhotoEditLogic.Corner? = null
                                    var moving = false
                                    detectDragGestures(
                                        onDragStart = { pos ->
                                            val n = toNorm(pos)
                                            if (mode == EditMode.CROP) {
                                                val (_, sz) = fit()
                                                corner = PhotoEditLogic.cornerAt(crop, n.x, n.y, handleR / sz.width)
                                                moving = corner == null && n.x in crop.left..crop.right && n.y in crop.top..crop.bottom
                                            } else {
                                                live = EditStroke(color, 0.012f, listOf(n))
                                            }
                                        },
                                        onDrag = { change, drag ->
                                            change.consume()
                                            val (_, sz) = fit()
                                            val dx = drag.x / sz.width
                                            val dy = drag.y / sz.height
                                            if (mode == EditMode.CROP) {
                                                val c = corner
                                                crop = when {
                                                    c != null -> PhotoEditLogic.dragCorner(crop, c, dx, dy)
                                                    moving -> PhotoEditLogic.move(crop, dx, dy)
                                                    else -> crop
                                                }
                                            } else {
                                                live = live?.let { it.copy(points = it.points + toNorm(change.position)) }
                                            }
                                        },
                                        onDragEnd = {
                                            live?.let { strokes.add(it) }
                                            live = null; corner = null; moving = false
                                        },
                                        onDragCancel = { live = null; corner = null; moving = false }
                                    )
                                }
                        ) {
                            area = size
                            val (o, sz) = fit()
                            drawImage(
                                image,
                                dstOffset = IntOffset(o.x.toInt(), o.y.toInt()),
                                dstSize = IntSize(sz.width.toInt(), sz.height.toInt())
                            )
                            for (s in strokes + listOfNotNull(live)) {
                                val path = Path()
                                s.points.forEachIndexed { i, p ->
                                    val x = o.x + p.x * sz.width; val y = o.y + p.y * sz.height
                                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                }
                                drawPath(path, s.color, style = Stroke(s.width * sz.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                            // Затемнение вне рамки и сама рамка с углами.
                            val l = o.x + crop.left * sz.width; val t = o.y + crop.top * sz.height
                            val r = o.x + crop.right * sz.width; val btm = o.y + crop.bottom * sz.height
                            val shade = Color.Black.copy(alpha = 0.55f)
                            drawRect(shade, Offset(o.x, o.y), Size(sz.width, t - o.y))
                            drawRect(shade, Offset(o.x, btm), Size(sz.width, o.y + sz.height - btm))
                            drawRect(shade, Offset(o.x, t), Size(l - o.x, btm - t))
                            drawRect(shade, Offset(r, t), Size(o.x + sz.width - r, btm - t))
                            if (mode == EditMode.CROP) {
                                drawRect(Color.White, Offset(l, t), Size(r - l, btm - t), style = Stroke(2.dp.toPx()))
                                for ((cx, cy) in listOf(l to t, r to t, l to btm, r to btm)) {
                                    drawCircle(Color.White, 7.dp.toPx(), Offset(cx, cy))
                                }
                            }
                        }
                    }
                }
            }
            if (mode == EditMode.DRAW) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (c in brushColors) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(c)
                                .border(if (c == color) 3.dp else 1.dp, if (c == color) Color.White else Color.Gray, CircleShape)
                                .clickable { color = c }
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(onClick = { mode = EditMode.CROP }) {
                    Icon(Icons.Filled.Crop, stringResource(R.string.photo_edit_crop), tint = if (mode == EditMode.CROP) Color.White else Color.Gray)
                }
                IconButton(onClick = { mode = EditMode.DRAW }) {
                    Icon(Icons.Filled.Brush, stringResource(R.string.photo_edit_draw), tint = if (mode == EditMode.DRAW) Color.White else Color.Gray)
                }
                IconButton(onClick = { rotate() }, enabled = base != null && !saving) {
                    Icon(Icons.Filled.RotateRight, stringResource(R.string.photo_edit_rotate), tint = Color.White)
                }
                IconButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }, enabled = strokes.isNotEmpty()) {
                    Icon(Icons.Filled.Undo, stringResource(R.string.photo_edit_undo), tint = if (strokes.isNotEmpty()) Color.White else Color.Gray)
                }
            }
        }
    }
}
