package ru.spiritus.android.ui.chat

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.BitmapCache
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.decodeAnimatedSticker
import ru.spiritus.android.ui.decodeStickerBitmap
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.stickerFileIsAnimated
import ru.spiritus.android.ui.stickerFileIsImage

/**
 * Ключ кэша стикера в чате (#100): предпочитаем stickerId — у снапшота-вложения ([AttachmentResponse.id])
 * он новый при каждой отправке, а стикер один и тот же. Без stickerId (старый сервер) — id вложения.
 * Расширения нет намеренно: формат определяется по сигнатуре файла.
 */
internal fun stickerCacheKey(att: AttachmentResponse): String = "sticker_${att.stickerId ?: att.id}"

/**
 * Стикер: WebP с прозрачностью, анимированный WebP/GIF или старый WebM-ролик (без звука и
 * аудиофокуса). Пока грузится — пульсирующая плашка того же размера, ошибка — повтор по тапу (#171).
 * [animate] = false — статичный кадр (сетка панели и паков).
 */
@SuppressLint("ViewConstructor")
class StickerView(context: Context, private val vm: MainViewModel, private val scope: CoroutineScope, private val animate: Boolean = true) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val skeleton = View(context)
    private var error: LinearLayout? = null
    private var video: TextureView? = null
    private var job: Job? = null
    private var key: String? = null
    private var retry: (() -> Unit)? = null
    /** Загрузка не удалась: тап по стикеру повторяет её вместо обычного действия. */
    val failed: Boolean get() = error != null
    private val pulse = ObjectAnimator.ofFloat(skeleton, View.ALPHA, 0.35f, 0.85f).apply {
        duration = 900
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
    }

    init {
        addView(skeleton, LayoutParams(MATCH, MATCH))
        addView(image, LayoutParams(MATCH, MATCH))
    }

    fun bind(att: AttachmentResponse) = load(stickerCacheKey(att)) { vm.api.downloadAttachmentTo(att.id, it) }

    fun bind(sticker: StickerResponse) = load("sticker_${sticker.id}") { vm.api.downloadStickerTo(sticker.packId, sticker.id, it) }

    /** Сообщение-стикер ещё без вложения — только плашка загрузки. */
    fun placeholder() { job?.cancel(); reset(); key = null }

    fun retryLoad() { retry?.invoke() }

    private fun load(cacheKey: String, download: suspend (File) -> Unit) {
        if (key == cacheKey && error == null && (image.drawable != null || video != null)) return
        job?.cancel()
        reset()
        key = cacheKey
        retry = { key = null; load(cacheKey, download) }
        if (!animate) BitmapCache.get("sticker:$cacheKey")?.let { showBitmap(it); return }
        job = scope.launch {
            val ready = try {
                withContext(Dispatchers.IO) {
                    val f = AttachmentCache.obtain(context, cacheKey) { download(it) }
                    if (!f.exists() || f.length() == 0L) null else decode(cacheKey, f)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            when (ready) {
                is Drawable -> { hideSkeleton(); image.setImageDrawable(ready); (ready as? Animatable)?.start() }
                is Bitmap -> showBitmap(ready)
                is File -> showVideo(ready)
                else -> showError()
            }
        }
    }

    private fun decode(cacheKey: String, f: File): Any? {
        if (animate && stickerFileIsAnimated(f)) decodeAnimatedSticker(f)?.let { return it }
        if (stickerFileIsImage(f) || stickerFileIsAnimated(f)) {
            val k = "sticker:$cacheKey"
            return BitmapCache.get(k) ?: decodeStickerBitmap(f)?.also { BitmapCache.put(k, it) }
        }
        if (animate) return f
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(f.absolutePath)
            r.getFrameAtTime(0)?.also { BitmapCache.put("sticker:$cacheKey", it) }
        } finally {
            runCatching { r.release() }
        }
    }

    private fun reset() {
        (image.drawable as? Animatable)?.stop()
        image.setImageDrawable(null)
        video?.let { removeView(it) }; video = null
        error?.let { removeView(it) }; error = null
        skeleton.background = roundRect(Theme.palette.soft, 12f.dp)
        skeleton.visibility = View.VISIBLE
        if (isAttachedToWindow) pulse.start()
    }

    private fun hideSkeleton() { pulse.cancel(); skeleton.visibility = View.GONE }

    private fun showBitmap(b: Bitmap) { hideSkeleton(); image.setImageBitmap(b) }

    private fun showError() {
        pulse.cancel()
        skeleton.alpha = 0.85f
        val col = context.vbox {
            gravity = Gravity.CENTER
            icon(R.drawable.ic_retry, 24.dp)
            text(context.getString(R.string.sticker_load_failed), Type.Caption, MATCH) {
                gravity = Gravity.CENTER
                color { it.muted }
                margins(8.dp, 4.dp, 8.dp, 0)
            }
        }
        error = col
        addView(col, LayoutParams(MATCH, WRAP, Gravity.CENTER))
    }

    private fun showVideo(f: File) {
        val tv = TextureView(context)
        tv.isOpaque = false
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            private var mp: MediaPlayer? = null
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                val p = MediaPlayer()
                mp = p
                p.setOnPreparedListener {
                    hideSkeleton()
                    applyVideoTransform(tv, it.videoWidth, it.videoHeight, tv.width, tv.height, centerCrop = false)
                    it.setVolume(0f, 0f)
                    it.isLooping = true
                    it.start()
                }
                p.setOnErrorListener { _, _, _ -> post { if (video === tv) { removeView(tv); video = null; showError() } }; true }
                runCatching {
                    p.setDataSource(f.absolutePath)
                    p.setSurface(Surface(st))
                    p.prepareAsync()
                }.onFailure { showError() }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { runCatching { mp?.release() }; mp = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        video = tv
        addView(tv, LayoutParams(MATCH, MATCH))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (skeleton.visibility == View.VISIBLE && error == null) pulse.start()
        (image.drawable as? Animatable)?.start()
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        (image.drawable as? Animatable)?.stop()
        super.onDetachedFromWindow()
    }
}
