package ru.spiritus.android.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.spacer
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Смена аватарки (профиль, группа, канал): камера / галерея / удаление → квадратная обрезка → JPEG.
 * [onGif] — GIF уходит как есть (#173): кадрирование убило бы анимацию; null — GIF обрезается как картинка.
 */
fun AppScreen.changeAvatar(
    hasPhoto: Boolean,
    onJpeg: suspend (ByteArray) -> Unit,
    onGif: (suspend (Uri) -> Unit)?,
    onDelete: suspend () -> Unit,
) {
    fun crop(bmp: Bitmap?) {
        if (bmp == null) { app.toast(string(R.string.photo_edit_failed)); return }
        app.overlays.show(CropOverlay(context, bmp) { out ->
            launch {
                onJpeg(withContext(Dispatchers.IO) {
                    ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
                })
            }
        })
    }
    val items = ArrayList<MenuItem>()
    items += MenuItem(string(R.string.profile_take_photo), R.drawable.ic_camera) {
        val file = File(File(context.cacheDir, "photos").apply { mkdirs() }, "avatar_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val take = {
            context.startForResult(ActivityResultContracts.TakePicture(), uri) { ok ->
                if (ok) launch { crop(withContext(Dispatchers.IO) { loadUpright(context, Uri.fromFile(file)) }) }
            }
        }
        // CAMERA объявлена в манифесте, поэтому системная камера требует выданного разрешения.
        context.requestPermissions(app.overlays, arrayOf(android.Manifest.permission.CAMERA), R.string.perm_camera_denied) { if (it) take() }
    }
    items += MenuItem(string(R.string.profile_choose_gallery), R.drawable.ic_image) {
        context.startForResult(ActivityResultContracts.PickVisualMedia(), PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) { uri ->
            if (uri != null) launch {
                if (onGif != null && context.contentResolver.getType(uri) == "image/gif") onGif(uri)
                else crop(withContext(Dispatchers.IO) { loadUpright(context, uri) })
            }
        }
    }
    if (hasPhoto) items += MenuItem(string(R.string.profile_delete_photo), R.drawable.ic_trash, danger = true) { launch { onDelete() } }
    app.overlays.show(Sheet(context, string(R.string.profile_change_photo), items))
}

/** Картинка до 2048 px по длинной стороне, повёрнутая по EXIF. */
fun loadUpright(context: Context, uri: Uri, maxSide: Int = 2048): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bmp = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val degrees = context.contentResolver.openInputStream(uri)?.use {
        when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } ?: 0
    if (degrees == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
}.getOrNull()

/** Полноэкранная квадратная обрезка: щипок — масштаб, перенос — положение, поворот на 90°. */
@SuppressLint("ViewConstructor")
class CropOverlay(context: Context, private var source: Bitmap, private val onDone: (Bitmap) -> Unit) : Overlay(context) {
    private lateinit var crop: CropView

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    override fun buildContent(): View = context.vbox {
        setBackgroundColor(0xFF000000.toInt())
        insetsPadding(top = true, bottom = true)
        hbox(MATCH, 56.dp) {
            pad(4.dp, 0)
            iconButton(R.drawable.ic_close, context.getString(R.string.common_cancel), { WHITE }) { dismiss() }
            text(context.getString(R.string.profile_change_avatar), Type.Toolbar) { setTextColor(WHITE); weight = 1f; pad(8.dp, 0) }
            iconButton(R.drawable.ic_check, context.getString(R.string.common_save), { WHITE }) { crop.result()?.let { dismiss(); onDone(it) } }
        }
        crop = add(CropView(context, source), MATCH, 0) { weight = 1f }
        hbox(MATCH, WRAP) {
            pad(16.dp, 8.dp)
            text(context.getString(R.string.profile_rotate), Type.Tab) { setTextColor(WHITE); pad(16.dp, 14.dp); clickable(20f.dp) { crop.rotate() } }
            spacer()
            text(context.getString(R.string.profile_reset), Type.Tab) { setTextColor(WHITE); pad(16.dp, 14.dp); clickable(20f.dp) { crop.reset(source) } }
        }
    }

    private companion object { const val WHITE = 0xFFFFFFFF.toInt() }
}

@SuppressLint("ViewConstructor")
private class CropView(context: Context, private var bmp: Bitmap) : View(context) {
    private var frame = 0f
    private var left0 = 0f
    private var top0 = 0f
    private var scale = 1f
    private var tx = 0f
    private var ty = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f.dp; color = 0xFFFFFFFF.toInt() }
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private var lastX = 0f
    private var lastY = 0f
    private var pointer = -1

    private val zoom = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val next = (scale * d.scaleFactor).coerceIn(cover(), cover() * 8f)
            val fx = d.focusX - left0; val fy = d.focusY - top0
            tx = fx - (fx - tx) * next / scale
            ty = fy - (fy - ty) * next / scale
            scale = next
            clamp(); invalidate()
            return true
        }
    })

    private fun cover() = max(frame / bmp.width, frame / bmp.height)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        frame = min(w, h) - 32f.dp
        left0 = (w - frame) / 2f
        top0 = (h - frame) / 2f
        center()
    }

    private fun center() {
        if (frame <= 0) return
        scale = cover()
        tx = (frame - bmp.width * scale) / 2f
        ty = (frame - bmp.height * scale) / 2f
        invalidate()
    }

    private fun clamp() {
        tx = tx.coerceIn(min(0f, frame - bmp.width * scale), 0f)
        ty = ty.coerceIn(min(0f, frame - bmp.height * scale), 0f)
    }

    fun rotate() {
        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(90f) }, true)
        center()
    }

    fun reset(source: Bitmap) { bmp = source; center() }

    fun result(): Bitmap? {
        if (frame <= 0) return null
        val size = (frame / scale).toInt().coerceIn(1, min(bmp.width, bmp.height))
        val x = (-tx / scale).toInt().coerceIn(0, bmp.width - size)
        val y = (-ty / scale).toInt().coerceIn(0, bmp.height - size)
        return Bitmap.createBitmap(bmp, x, y, size, size)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(left0 + tx, top0 + ty)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bmp, 0f, 0f, paint)
        canvas.restore()
        val r = left0 + frame; val b = top0 + frame
        canvas.drawRect(0f, 0f, width.toFloat(), top0, shade)
        canvas.drawRect(0f, b, width.toFloat(), height.toFloat(), shade)
        canvas.drawRect(0f, top0, left0, b, shade)
        canvas.drawRect(r, top0, width.toFloat(), b, shade)
        canvas.drawRect(left0, top0, r, b, border)
        canvas.drawCircle(left0 + frame / 2, top0 + frame / 2, frame / 2, border)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        zoom.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pointer = e.getPointerId(0); lastX = e.x; lastY = e.y }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pointer)
                if (i >= 0) {
                    if (!zoom.isInProgress) { tx += e.getX(i) - lastX; ty += e.getY(i) - lastY; clamp(); invalidate() }
                    lastX = e.getX(i); lastY = e.getY(i)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) {
                val i = if (e.actionIndex == 0) 1 else 0
                pointer = e.getPointerId(i); lastX = e.getX(i); lastY = e.getY(i)
            }
        }
        return true
    }
}
