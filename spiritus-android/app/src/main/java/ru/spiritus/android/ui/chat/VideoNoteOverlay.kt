package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.ui.applyVideoTransform
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.textView

/**
 * Оверлей кружка (перенос `VideoNoteOverlay`, #253): затемнение перехватывает касания фона,
 * сверху круг камеры (CameraX PreviewView) с ободом-таймером к лимиту 3:00 и pinch-zoom (#177),
 * на замке — удалить / стоп / сменить камеру, в предпросмотре — кружок с перемоткой и «Переснять / Отправить».
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class VideoNoteOverlay(context: Context, private val video: VideoNoteRecorder, private val scope: CoroutineScope) : FrameLayout(context) {
    private val circleSize = minOf(280.dp, (resources.displayMetrics.widthPixels * 0.78f).toInt())
    private val title: TextView = context.textView(null, Type.RowTitle)
    private val circleBox = FrameLayout(context)
    private val ring = TimerRing(context)
    private val hint: TextView = context.textView(null, Type.Preview)
    private val seek = SeekBar(context)
    private val seekLabel: TextView = context.textView(null, Type.Caption)
    private val lockedRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val previewRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private var texture: TextureView? = null
    private var player: MediaPlayer? = null
    private var previewFor: String? = null
    private var posJob: Job? = null
    var cancelled = false
    var sending = false

    init {
        setBackgroundColor(0x9E000000.toInt())
        isClickable = true
        setOnTouchListener { _, _ -> true }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(16.dp, 72.dp, 16.dp, 0)
            insetsPadding(top = true)
        }
        addView(top, LayoutParams(MATCH, WRAP))
        top.addView(title)
        top.addView(circleBox, LinearLayout.LayoutParams(circleSize + 20.dp, circleSize + 20.dp).apply { topMargin = 8.dp })
        circleBox.addView(ring, LayoutParams(MATCH, MATCH))
        top.addView(hint, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = 8.dp })
        top.addView(seek, LinearLayout.LayoutParams(circleSize, WRAP).apply { topMargin = 8.dp })
        top.addView(seekLabel)
        seekLabel.setTextColor(0xD9FFFFFF.toInt())
        seek.progressTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        seek.thumbTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) runCatching { player?.seekTo(v) } }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })

        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 16.dp, 16.dp, 72.dp)
            insetsPadding(bottom = true)
        }
        addView(bottom, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        bottom.addView(lockedRow, LinearLayout.LayoutParams(MATCH, WRAP))
        bottom.addView(previewRow, LinearLayout.LayoutParams(MATCH, WRAP))
        lockedRow.addView(iconBtn(R.drawable.ic_trash, R.string.chat_cancel_voice) { video.discard() }, LinearLayout.LayoutParams(0, 56.dp, 1f))
        lockedRow.button(context.getString(R.string.video_record_stop)) { video.enterPreview() }
        lockedRow.addView(iconBtn(R.drawable.ic_flip_camera, R.string.video_switch_camera) { video.switchCamera() }, LinearLayout.LayoutParams(0, 56.dp, 1f))
        previewRow.button(context.getString(R.string.video_reshoot), filled = false) { video.reshoot() }
        previewRow.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        previewRow.button(context.getString(R.string.common_send)) { if (!sending) video.sendPreview() }

        // #177: pinch-zoom двумя пальцами по кружку записи.
        val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { video.pinchZoom(d.scaleFactor); return true }
        })
        circleBox.setOnTouchListener { _, e -> scale.onTouchEvent(e); true }
        Theme.apply(this)
    }

    private fun iconBtn(icon: Int, desc: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon); scaleType = ImageView.ScaleType.CENTER
        imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        contentDescription = context.getString(desc)
        setOnClickListener { onClick() }
    }

    fun render() {
        val previewing = video.state == "preview"
        title.text = if (previewing) formatDuration(video.sec).ifEmpty { "0:00" } else "● ${formatDuration(video.sec).ifEmpty { "0:00" }} / 3:00"
        title.setTextColor(if (previewing) 0xFFFFFFFF.toInt() else 0xFFFF4D4D.toInt())
        hint.visibility = if (video.state == "holding") View.VISIBLE else View.GONE
        hint.text = context.getString(if (cancelled) R.string.record_swipe_cancel else R.string.record_swipe_lock)
        hint.setTextColor(if (cancelled) Theme.palette.danger else 0xCCFFFFFF.toInt())
        lockedRow.visibility = if (video.state == "locked") View.VISIBLE else View.GONE
        previewRow.visibility = if (previewing) View.VISIBLE else View.GONE
        seek.visibility = if (previewing) View.VISIBLE else View.GONE
        seekLabel.visibility = seek.visibility
        ring.visibility = if (previewing) View.GONE else View.VISIBLE
        ring.progress = (video.sec / 180f).coerceIn(0f, 1f)
        if (previewing) showPreview() else showCamera()
    }

    private fun showCamera() {
        stopPreview()
        val pv = video.previewView
        if (pv.parent !== circleBox) {
            (pv.parent as? ViewGroup)?.removeView(pv)
            pv.outlineProvider = OvalOutline
            pv.clipToOutline = true
            pv.setBackgroundColor(0xFF333333.toInt())
            circleBox.addView(pv, 0, LayoutParams(circleSize, circleSize, Gravity.CENTER))
        }
    }

    private fun showPreview() {
        (video.previewView.parent as? ViewGroup)?.removeView(video.previewView)
        val f = video.file ?: return
        if (previewFor == f.absolutePath) return
        stopPreview()
        previewFor = f.absolutePath
        val tv = TextureView(context).apply {
            isOpaque = false
            outlineProvider = OvalOutline
            clipToOutline = true
            // #452: тап по кружку в предпросмотре — пауза / продолжить.
            setOnClickListener { player?.let { p -> runCatching { if (p.isPlaying) p.pause() else p.start() } } }
        }
        texture = tv
        circleBox.addView(tv, 0, LayoutParams(circleSize, circleSize, Gravity.CENTER))
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                val mp = MediaPlayer()
                player = mp
                runCatching {
                    mp.setDataSource(f.absolutePath)
                    mp.setSurface(Surface(st))
                    mp.isLooping = true
                    mp.prepare()
                    if (mp.videoWidth > 0) applyVideoTransform(tv, mp.videoWidth, mp.videoHeight, w, h, centerCrop = true)
                    seek.max = mp.duration.coerceAtLeast(1)
                    mp.start()
                }
                posJob?.cancel()
                posJob = scope.launch {
                    while (true) {
                        runCatching { seek.progress = mp.currentPosition; seekLabel.text = "${formatDuration(mp.currentPosition / 1000).ifEmpty { "0:00" }} / ${formatDuration(mp.duration / 1000)}" }
                        delay(100)
                    }
                }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            // #418: изнутри колбэка вид НЕ удаляем — система сама в середине releaseSurfaceTexture
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { stopPreview(removeView = false); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    /**
     * #399: повторный вход безопасен. Раньше поле обнулялось ПОСЛЕ removeView: удаление отсоединяет TextureView →
     * onSurfaceTextureDestroyed → снова stopPreview → снова removeView того же вида → StackOverflowError при закрытии
     * кружка. Теперь сначала забираем вид и снимаем слушатель, потом удаляем.
     * #418: из onSurfaceTextureDestroyed ([removeView] = false) вид не удаляем вовсе: удаление внутри колбэка — вложенный
     * releaseSurfaceTexture, он освобождает и обнуляет поверхность, и внешний вызов падал с NPE на SurfaceTexture.release().
     */
    private fun stopPreview(removeView: Boolean = true) {
        posJob?.cancel()
        posJob = null
        val mp = player
        player = null
        runCatching { mp?.release() }
        val tv = texture
        texture = null
        previewFor = null
        if (tv != null && removeView) {
            tv.surfaceTextureListener = null
            (tv.parent as? ViewGroup)?.removeView(tv)
        }
    }

    override fun onDetachedFromWindow() {
        stopPreview()
        (video.previewView.parent as? ViewGroup)?.removeView(video.previewView)
        super.onDetachedFromWindow()
    }

    private object OvalOutline : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
    }

    /** Красный обод вокруг круга, заполняется к лимиту 3 минуты. */
    private class TimerRing(context: Context) : View(context) {
        var progress = 0f; set(v) { field = v; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f.dp; color = 0xFFFF3B30.toInt(); strokeCap = Paint.Cap.ROUND }
        private val r = RectF()
        override fun onDraw(c: Canvas) {
            val s = 2f.dp
            r.set(s, s, width - s, height - s)
            c.drawArc(r, -90f, 360f * progress, false, paint)
        }
    }

}
