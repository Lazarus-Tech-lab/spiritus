package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo
import ru.spiritus.android.core.downloads.FileDownloads
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.AttachmentAspectStore
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.tint
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible

/** TextureView растягивает буфер на весь View — матрица возвращает пропорции видео. */
internal fun applyVideoTransform(view: TextureView, videoW: Int, videoH: Int, viewW: Int, viewH: Int, centerCrop: Boolean) {
    if (videoW <= 0 || videoH <= 0 || viewW <= 0 || viewH <= 0) return
    val sx = viewW.toFloat() / videoW
    val sy = viewH.toFloat() / videoH
    val k = if (centerCrop) maxOf(sx, sy) else minOf(sx, sy)
    view.setTransform(Matrix().apply { setScale(k / sx, k / sy, viewW / 2f, viewH / 2f) })
}

/** Воспроизведение файла на TextureView; ресурсы освобождаются вместе с поверхностью. */
@SuppressLint("ViewConstructor")
class PlayerTexture(context: Context, private val file: File, private val crop: Boolean, private val loop: Boolean, private val onReady: (MediaPlayer) -> Unit, private val onError: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    var player: MediaPlayer? = null
        private set
    /** Проигрыватель закрыт (View ушёл с экрана). */
    var onReleased: () -> Unit = {}

    init { isOpaque = false; surfaceTextureListener = this }

    private fun fit(p: MediaPlayer) = applyVideoTransform(this, p.videoWidth, p.videoHeight, width, height, crop)

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        val p = MediaPlayer()
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        p.setOnPreparedListener { player = it; it.isLooping = loop; fit(it); onReady(it) }
        p.setOnErrorListener { _, _, _ -> onError(); true }
        pending = p
        runCatching {
            p.setDataSource(file.absolutePath)
            p.setSurface(Surface(st))
            p.prepareAsync()
        }.onFailure { onError() }
    }
    private var pending: MediaPlayer? = null

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { player?.let { fit(it) } }
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        runCatching { pending?.release() }
        pending = null
        player = null
        onReleased()
        return true
    }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
}

/** Первый кадр ролика (кэшируется на диске). */
internal suspend fun videoPoster(context: Context, id: String, file: File): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val frameFile = AttachmentCache.file(context, "videoframe_$id.jpg")
        if (frameFile.exists() && frameFile.length() > 0) return@runCatching BitmapFactory.decodeFile(frameFile.absolutePath)
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            r.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.also { f ->
                runCatching { frameFile.outputStream().use { f.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
            }
        } finally {
            runCatching { r.release() }
        }
    }.getOrNull()
}

/**
 * Видео в ленте: обычное (прямоугольник по пропорциям) и кружок (#14). До тапа — постер; кружок при
 * воспроизведении раскрывается и показывает обод перемотки. Файл грузится сам, если разрешает
 * автозагрузка (#24), иначе — кнопка «Скачать» с прогрессом.
 */
@SuppressLint("ViewConstructor")
class VideoAttachmentView(
    context: Context, private val vm: MainViewModel, private val scope: CoroutineScope,
    private val att: AttachmentResponse, private val key: ByteArray?, private val onStart: () -> Unit, private val onLong: () -> Unit,
) : LinearLayout(context) {
    private val round = att.kind == "VIDEO_MESSAGE"
    private val box = Box()
    private val poster = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val play = ImageView(context).apply {
        setImageResource(R.drawable.ic_play)
        imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        background = oval(0x8C000000.toInt())
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(if (round) R.string.chat_video_message else R.string.reply_kind_video)
    }
    private val status = FrameLayout(context)
    private val ring = SeekRing(context)
    private val label = TextView(context).apply { includeFontPadding = false; setTextColor(Color.WHITE); textSize = 12f }
    private var texture: PlayerTexture? = null
    private var file: File? = null
    private var ratio = AttachmentAspectStore.get(context, att.id) ?: (16f / 9f)
    private var playing = false
    private var expanded = false
    private var durationMs = (att.durationSec ?: 0) * 1000
    private var ticker: Job? = null
    private var broken = false
    private val focus = MediaAudioFocus(context, AudioAttributes.CONTENT_TYPE_MOVIE) { pause() }

    init {
        orientation = VERTICAL
        gravity = if (round) Gravity.CENTER_HORIZONTAL else Gravity.START
        box.setBackgroundColor(Color.BLACK)
        box.clipRound(if (round) 1000f.dp else 12f.dp)
        box.addView(poster, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(play, FrameLayout.LayoutParams(52.dp, 52.dp, Gravity.CENTER))
        box.addView(status, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        box.addView(ring, FrameLayout.LayoutParams(MATCH, MATCH))
        label.background = ru.spiritus.android.ui.kit.roundRect(0x8C000000.toInt(), 9f.dp)
        label.setPadding(6.dp, 3.dp, 6.dp, 3.dp)
        box.addView(label, FrameLayout.LayoutParams(WRAP, WRAP, if (round) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.TOP or Gravity.START).apply {
            setMargins(8.dp, 8.dp, 8.dp, if (round) 14.dp else 8.dp)
        })
        addView(box, LayoutParams(if (round) 190.dp else MATCH, if (round) 190.dp else WRAP))
        ring.visible = false
        ring.onSeek = { f -> texture?.player?.let { runCatching { it.seekTo((f * durationMs).toInt()) } }; tick(f) }
        ring.onCenterTap = { toggle() }
        play.visible = false
        label.text = formatDuration(att.durationSec)
        label.visible = label.text.isNotEmpty()
        box.setOnClickListener { if (broken) file?.let { openFile(context, it, att.contentType) } else toggle() }
        box.setOnLongClickListener { onLong(); true }
        ring.setOnLongClickListener { onLong(); true }
        scope.launch { prepare() }
    }

    private suspend fun prepare() {
        val cfg = vm.settings.autoDownload.first()
        val allowed = cfg.allows(MediaKind.VIDEO, att.sizeBytes, NetworkInfo.isWifi(context))
        val cached = withContext(Dispatchers.IO) { isAttachmentCached(context, att.id) }
        if (!allowed && !cached) { showDownload(context.getString(R.string.autodl_off_hint)); return }
        spinner()
        try {
            ready(downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.mp4", key))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showDownload(null)
        }
    }

    private suspend fun ready(f: File) {
        file = f
        status.removeAllViews()
        play.visible = !playing
        videoPoster(context, att.id, f)?.let {
            poster.setImageBitmap(it)
            if (!round) { AttachmentAspectStore.put(context, att.id, it.width, it.height); setRatio(it.width.toFloat() / it.height.coerceAtLeast(1)) }
        }
    }

    private fun setRatio(r: Float) { if (r > 0 && r != ratio) { ratio = r; box.requestLayout() } }

    private fun spinner() {
        status.removeAllViews()
        status.addView(ProgressBar(context).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE) }, FrameLayout.LayoutParams(32.dp, 32.dp, Gravity.CENTER))
    }

    private fun whiteText(parent: LinearLayout, s: CharSequence, alpha: Int = 255) = parent.text(s, Type.Caption) {
        gravity = Gravity.CENTER
        color { Color.argb(alpha, 255, 255, 255) }
    }

    private fun showDownload(hint: String?) {
        status.removeAllViews()
        status.addView(context.vbox {
            gravity = Gravity.CENTER
            pad(12.dp)
            add(ImageView(context).apply { setImageResource(R.drawable.ic_download); imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE) }, 32.dp, 32.dp)
            whiteText(this, context.getString(R.string.action_download) + " · " + formatFileSize(att.sizeBytes)).margins(top = 4.dp)
            if (hint != null) whiteText(this, hint, 170).margins(top = 2.dp)
            setOnClickListener { download() }
            setOnLongClickListener { onLong(); true }
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
    }

    private fun download() {
        status.removeAllViews()
        status.addView(DownloadBar(context, att.id, scope, white = true), FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        startDownload(context, vm, att, key) { f -> if (f != null && f.length() > 0) ready(f) else showDownload(null) }
    }

    private fun toggle() {
        val f = file ?: return
        if (playing) { pause(); return }
        onStart()
        if (!focus.request()) return
        playing = true
        play.visible = false
        if (round) setExpanded(true)
        val t = texture
        if (t != null) { t.player?.start(); startTicker(); return }
        val nt = PlayerTexture(context, f, crop = round, loop = false, onReady = { p ->
            if (p.duration > 0) durationMs = p.duration
            if (!round && p.videoWidth > 0) setRatio(p.videoWidth.toFloat() / p.videoHeight.coerceAtLeast(1))
            p.setOnCompletionListener { finished() }
            if (playing) { p.start(); startTicker() }
        }, onError = { showBroken() })
        nt.onReleased = { focus.abandon(); ticker?.cancel(); playing = false; texture = null; if (file != null && !broken) play.visible = true }
        texture = nt
        box.addView(nt, 1, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun showBroken() {
        broken = true
        finished()
        play.visible = false
        status.removeAllViews()
        status.addView(context.vbox { gravity = Gravity.CENTER; pad(12.dp); whiteText(this, context.getString(R.string.video_play_error)); whiteText(this, context.getString(R.string.chat_open_file)).margins(top = 6.dp) })
    }

    fun pause() {
        runCatching { texture?.player?.pause() }
        ticker?.cancel()
        focus.abandon()
        playing = false
        play.visible = !broken && file != null && !expanded
        ring.paused = true
    }

    private fun finished() {
        pause()
        setExpanded(false)
        val t = texture
        texture = null
        if (t != null) { t.onReleased = {}; box.removeView(t) }
        label.text = formatDuration(att.durationSec)
        label.visible = label.text.isNotEmpty()
        play.visible = !broken && file != null
    }

    private fun startTicker() {
        ring.paused = false
        ticker?.cancel()
        ticker = scope.launch {
            while (playing) {
                texture?.player?.let { p -> runCatching { if (durationMs > 0 && !ring.scrubbing) tick(p.currentPosition.toFloat() / durationMs) } }
                delay(100)
            }
        }
    }

    private fun tick(f: Float) {
        ring.progress = f
        label.text = "${formatDurationRecording((f * durationMs / 1000).toInt())} / ${formatDurationRecording(durationMs / 1000)}"
        label.visible = true
    }

    private fun setExpanded(e: Boolean) {
        if (expanded == e) return
        expanded = e
        ring.visible = e
        val target = if (e) minOf(280.dp, (resources.displayMetrics.widthPixels * 0.78f).toInt()) else 190.dp
        android.animation.ValueAnimator.ofInt(box.width.takeIf { it > 0 } ?: 190.dp, target).apply {
            duration = 200
            addUpdateListener { a -> box.layoutParams = box.layoutParams.apply { width = a.animatedValue as Int; height = a.animatedValue as Int } }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        if (playing) pause()
        super.onDetachedFromWindow()
    }

    private inner class Box : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (round) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return }
            var w = MeasureSpec.getSize(widthMeasureSpec)
            var h = (w / ratio).toInt()
            val max = 420.dp
            if (h > max) { h = max; w = (h * ratio).toInt().coerceAtLeast(160.dp).coerceAtMost(w) }
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
    }
}

/**
 * Обод перемотки раскрытого кружка: жест у края двигает позицию, тап по центру — пауза/продолжение.
 * На паузе обод и точка толще.
 */
class SeekRing(context: Context) : View(context) {
    var progress = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    var paused = false
        set(value) { field = value; invalidate() }
    var scrubbing = false
        private set
    var onSeek: (Float) -> Unit = {}
    var onCenterTap: () -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    override fun onDraw(canvas: Canvas) {
        val stroke = if (paused) 6f.dp else 4f.dp
        val r = minOf(width, height) / 2f - 8f.dp
        val cx = width / 2f
        val cy = height / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = 0x47FFFFFF
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = Color.WHITE
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360f * progress, false, paint)
        val a = Math.toRadians(-90.0 + 360.0 * progress)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat(), if (paused) 7f.dp else 5f.dp, paint)
    }

    private fun fractionAt(x: Float, y: Float): Float {
        val deg = Math.toDegrees(atan2((y - height / 2f).toDouble(), (x - width / 2f).toDouble())).toFloat()
        return ((deg + 90f + 360f) % 360f) / 360f
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val d = hypot(e.x - width / 2f, e.y - height / 2f)
                val outer = minOf(width, height) / 2f
                if (d in (outer - 28.dp)..outer) {
                    scrubbing = true
                    parent.requestDisallowInterceptTouchEvent(true)
                    seek(e)
                    return true
                }
                setOnClickListener { onCenterTap() }
            }
            MotionEvent.ACTION_MOVE -> if (scrubbing) { seek(e); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (scrubbing) { scrubbing = false; return true }
        }
        // Тап и долгое нажатие по центру — обычные нажатия View.
        return super.onTouchEvent(e)
    }

    private fun seek(e: MotionEvent) { progress = fractionAt(e.x, e.y); onSeek(progress) }
}

/** Прогресс скачивания с паузой и отменой ([FileDownloads]); скрыт, пока загрузки нет. */
@SuppressLint("ViewConstructor")
class DownloadBar(context: Context, private val attId: String, scope: CoroutineScope, white: Boolean = false, private val onState: (FileDownloads.DownloadState?) -> Unit = {}) : LinearLayout(context) {
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)
    private lateinit var size: TextView
    private lateinit var pause: ImageView
    private var job: Job? = null
    private val scope = scope

    init {
        orientation = VERTICAL
        pad(if (white) 12.dp else 0, 0)
        addView(bar, LayoutParams(MATCH, 6.dp))
        hbox {
            size = text(null, Type.Caption, 0) {
                (layoutParams as LayoutParams).weight = 1f
                color { if (white) Color.WHITE else it.muted }
            }
            pause = smallButton(R.drawable.ic_pause, white, R.string.download_pause) {
                if (FileDownloads.state.value[attId]?.paused == true) FileDownloads.resume(attId) else FileDownloads.pause(attId)
            }
            smallButton(R.drawable.ic_close, white, R.string.download_cancel) { FileDownloads.cancel(attId) }
        }
    }

    private fun LinearLayout.smallButton(res: Int, white: Boolean, desc: Int, onClick: () -> Unit): ImageView = add(ImageView(context).apply {
        setImageResource(res)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(8.dp, 8.dp, 8.dp, 8.dp)
        contentDescription = context.getString(desc)
        tint { if (white) Color.WHITE else it.muted }
        setOnClickListener { onClick() }
    }, 36.dp, 36.dp)

    private fun render(s: FileDownloads.DownloadState?) {
        onState(s)
        bar.isIndeterminate = s == null || (s.fraction == null && !s.paused)
        bar.max = 1000
        s?.fraction?.let { bar.progress = (it * 1000).toInt() }
        size.text = if (s == null) "" else formatFileSize(s.read) + if (s.total > 0) " / ${formatFileSize(s.total)}" else ""
        val paused = s?.paused == true
        pause.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        pause.contentDescription = context.getString(if (paused) R.string.download_resume else R.string.download_pause)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        job?.cancel()
        job = scope.launch { FileDownloads.state.collect { render(it[attId]) } }
    }

    override fun onDetachedFromWindow() { job?.cancel(); super.onDetachedFromWindow() }
}

/** m:ss для записи и перемотки (0 — «0:00»). */
internal fun formatDurationRecording(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)
