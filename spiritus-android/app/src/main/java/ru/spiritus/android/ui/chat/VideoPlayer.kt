package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.media.AudioAttributes
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.textView
import kotlin.math.abs

/**
 * Полноэкранный просмотр видео (#265): по тапу на видео в ленте. Сразу играет со звуком; тап по
 * кадру — показать/скрыть панели, пауза/продолжение, перемотка, время; свайп вниз или «Назад» —
 * закрыть. Кружки (VIDEO_MESSAGE) по-прежнему играют прямо в ленте.
 */
@SuppressLint("ViewConstructor")
class VideoPlayerOverlay(context: Context, private val scope: CoroutineScope, private val path: String) : Overlay(context) {
    override val cancelable: Boolean get() = true
    private val surface = SurfaceView(context)
    private var player: MediaPlayer? = null
    private var prepared = false
    private var seekInFlight = false
    private var pendingSeekMs: Long? = null
    private var seekStartedAt = 0L
    /** Ролик не открылся — при возврате из фона заново не пробуем (и не сыплем тостами). */
    private var failed = false
    private var videoMime: String? = null
    private var progressJob: Job? = null
    private var userSeeking = false
    private val focus = MediaAudioFocus(context.applicationContext, AudioAttributes.CONTENT_TYPE_MOVIE) { pause() }
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var playBtn: ImageView
    private lateinit var seek: SeekBar
    private lateinit var time: TextView
    private lateinit var frame: FrameLayout
    private var controlsVisible = true
    private val systemBars by lazy { ViewerChrome(frame) { emptyList() } } // #430: строка состояния и навигация прячутся вместе с панелями

    override fun buildContent(): View {
        frame = SwipeDownFrame(context) { dismiss() }.apply { setBackgroundColor(0xFF000000.toInt()) }
        frame.addView(surface, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                val mp = player
                if (mp == null) { prepare(holder); return }
                // Вернулись из фона: вывод — на новую поверхность, кадр паузы перерисовываем seek на текущую позицию.
                runCatching { mp.setDisplay(holder); if (prepared) seekTo(mp.currentPosition.toLong(), MediaPlayer.SEEK_CLOSEST) }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {}
            // Поверхность пропадает и при сворачивании приложения: ставим на паузу и отцепляем вывод,
            // позиция сохраняется. Плеер освобождается при закрытии просмотра.
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                val mp = player ?: return
                if (prepared && mp.isPlaying) pause()
                runCatching { mp.setDisplay(null) }
            }
        })
        frame.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, oldR, oldB -> if (r - l != oldR - ol || b - t != oldB - ot) fit() }
        frame.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { release() }
        })
        frame.setOnClickListener { setControls(!controlsVisible) }

        top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            insetsPadding(top = true)
        }
        top.addView(icon(R.drawable.ic_close, R.string.common_close) { dismiss() }, LinearLayout.LayoutParams(48.dp, 48.dp))
        frame.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            setPadding(8.dp, 4.dp, 16.dp, 4.dp)
            insetsPadding(bottom = true)
        }
        playBtn = icon(R.drawable.ic_pause, R.string.video_play_pause) { if (player?.isPlaying == true) pause() else play() }
        bottom.addView(playBtn, LinearLayout.LayoutParams(48.dp, 48.dp))
        seek = SeekBar(context).apply {
            max = 1000
            val white = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            progressTintList = white; thumbTintList = white
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) seekTarget(p)?.let { seekTo(it, MediaPlayer.SEEK_CLOSEST_SYNC) }
                    renderTime()
                }
                override fun onStartTrackingTouch(s: SeekBar) { userSeeking = true }
                override fun onStopTrackingTouch(s: SeekBar) {
                    userSeeking = false
                    pendingSeekMs = null
                    seekTarget(s.progress)?.let { seekTo(it, MediaPlayer.SEEK_CLOSEST) }
                }
            })
        }
        bottom.addView(seek, LinearLayout.LayoutParams(0, WRAP, 1f))
        time = context.textView("0:00", Type.Time).apply { setTextColor(0xFFFFFFFF.toInt()) }
        bottom.addView(time, LinearLayout.LayoutParams(WRAP, WRAP))
        frame.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        onDismiss = { systemBars.restore(); release() }
        return frame
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private fun icon(res: Int, desc: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(res); scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        contentDescription = context.getString(desc)
        setOnClickListener { onClick() }
    }

    private fun setControls(visible: Boolean) {
        controlsVisible = visible
        systemBars.set(!visible)
        top.animate().alpha(if (visible) 1f else 0f).setDuration(150).start()
        bottom.animate().alpha(if (visible) 1f else 0f).setDuration(150).start()
        top.isEnabled = visible
        playBtn.isClickable = visible; seek.isEnabled = visible
    }

    private fun prepare(holder: SurfaceHolder) {
        if (player != null || failed) return
        val mp = MediaPlayer()
        mp.setAudioAttributes(focus.audioAttributes())
        mp.setScreenOnWhilePlaying(true)
        mp.setOnPreparedListener {
            prepared = true
            AppLog.i("video", "fullscreen prepared ${it.videoWidth}x${it.videoHeight} duration=${it.duration}ms")
            fit(); play()
        }
        mp.setOnVideoSizeChangedListener { _, _, _ -> fit() }
        mp.setOnCompletionListener { playBtn.setImageResource(R.drawable.ic_play); focus.abandon(); setControls(true) }
        mp.setOnSeekCompleteListener { seekInFlight = false; pendingSeekMs?.let { pendingSeekMs = null; seekTo(it, MediaPlayer.SEEK_CLOSEST_SYNC) } }
        // #429: лаги и ошибки декодера — в журнал, иначе в «Отправить логи» о них ни слова.
        mp.setOnInfoListener { _, what, extra ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_TRACK_LAGGING || what == MediaPlayer.MEDIA_INFO_NOT_SEEKABLE) {
                AppLog.w("video", "fullscreen info what=$what extra=$extra ${mp.videoWidth}x${mp.videoHeight} mime=$videoMime")
            }
            false
        }
        mp.setOnErrorListener { _, what, extra -> onError(what, extra, null); true }
        player = mp
        runCatching { mp.setDataSource(path); mp.setDisplay(holder); mp.prepareAsync() }.onFailure { onError(-1, -1, it) }
        scope.launch {
            videoMime = withContext(Dispatchers.IO) { probeVideoMime(path) }
            AppLog.i("video", "fullscreen open mime=$videoMime")
        }
    }

    private fun onError(what: Int, extra: Int, t: Throwable?) {
        AppLog.w("video", "fullscreen MediaPlayer error what=$what extra=$extra mime=$videoMime", t)
        release()
        failed = true
        playBtn.setImageResource(R.drawable.ic_play)
        setControls(true)
        Toast.makeText(context, context.getString(R.string.video_play_error), Toast.LENGTH_SHORT).show()
    }

    /** #429: mime и профиль видеодорожки — для диагностики «рассыпающихся» роликов. */
    private fun probeVideoMime(path: String): String? = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(path)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.let { f ->
                    val profile = if (f.containsKey(MediaFormat.KEY_PROFILE)) " profile=${f.getInteger(MediaFormat.KEY_PROFILE)}" else ""
                    "${f.getString(MediaFormat.KEY_MIME)}$profile"
                }
        } finally { ex.release() }
    }.getOrNull()

    /**
     * #429: вывод в SurfaceView — декодер пишет прямо в слой композитора, без копирования через GPU,
     * как было с TextureView (на тяжёлых роликах — 4K, HEVC 10-bit — кадры терялись и «рассыпались»).
     * Размер SurfaceView подгоняем под пропорции ролика, по центру кадра.
     */
    private fun fit() {
        val mp = player ?: return
        val vw = mp.videoWidth; val vh = mp.videoHeight
        val fw = frame.width; val fh = frame.height
        if (vw <= 0 || vh <= 0 || fw <= 0 || fh <= 0) return
        val scale = minOf(fw.toFloat() / vw, fh.toFloat() / vh)
        val w = (vw * scale).toInt(); val h = (vh * scale).toInt()
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width == w && lp.height == h) return
        lp.width = w; lp.height = h; lp.gravity = Gravity.CENTER
        surface.layoutParams = lp
    }

    /** #429: при перетаскивании — не больше одного seek «в полёте», иначе декодер захлёбывается и кадр замирает с артефактами. */
    private fun seekTo(ms: Long, mode: Int) {
        val mp = player ?: return
        if (!prepared) return
        // Страховка: если onSeekComplete не пришёл (бывает на части устройств), через 500 мс seek снова пускаем.
        val now = android.os.SystemClock.uptimeMillis()
        if (seekInFlight && mode == MediaPlayer.SEEK_CLOSEST_SYNC && now - seekStartedAt < 500) { pendingSeekMs = ms; return }
        seekInFlight = true
        seekStartedAt = now
        runCatching { mp.seekTo(ms, mode) }.onFailure { seekInFlight = false }
    }

    private fun seekTarget(p: Int): Long? {
        val mp = player ?: return null
        if (!prepared || mp.duration <= 0) return null
        return (p / 1000.0 * mp.duration).toLong()
    }

    private fun play() {
        val mp = player ?: return
        if (!prepared || !focus.request()) return
        VoicePlayer.stop()
        mp.start()
        playBtn.setImageResource(R.drawable.ic_pause)
        progressJob?.cancel()
        progressJob = scope.launch {
            while (player === mp && mp.isPlaying) {
                if (!userSeeking && mp.duration > 0) seek.progress = (mp.currentPosition * 1000L / mp.duration).toInt()
                renderTime()
                delay(200)
            }
        }
        // Панели прячутся, чтобы не закрывать кадр; тап по кадру — вернуть.
        scope.launch { delay(2500); if (player === mp && mp.isPlaying) setControls(false) }
    }

    private fun pause() {
        player?.takeIf { prepared && it.isPlaying }?.pause()
        playBtn.setImageResource(R.drawable.ic_play)
        focus.abandon()
        setControls(true)
    }

    private fun renderTime() {
        val mp = player ?: return
        if (!prepared) return
        time.text = "${formatDuration(mp.currentPosition / 1000)} / ${formatDuration(mp.duration / 1000)}"
    }

    private fun release() {
        progressJob?.cancel()
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        prepared = false
        seekInFlight = false
        pendingSeekMs = null
        focus.abandon()
    }

    /** Свайп вниз по кадру закрывает просмотр (как у фото, #165). */
    @SuppressLint("ViewConstructor")
    private class SwipeDownFrame(context: Context, private val onDismiss: () -> Unit) : FrameLayout(context) {
        private var x0 = 0f; private var y0 = 0f; private var dragging = false
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; dragging = false }
                MotionEvent.ACTION_MOVE -> if (abs(e.rawY - y0) > 24.dp && abs(e.rawY - y0) > abs(e.rawX - x0) * 1.5f) { dragging = true; return true }
            }
            return false
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(e)
            val dy = e.rawY - y0 // #345: закрывается свайпом и вниз, и вверх
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { translationY = dy; alpha = 1f - (abs(dy) / height).coerceIn(0f, 0.6f) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    if (abs(dy) > 120.dp) onDismiss() else { animate().translationY(0f).alpha(1f).setDuration(150).start() }
                }
            }
            return true
        }
    }
}

