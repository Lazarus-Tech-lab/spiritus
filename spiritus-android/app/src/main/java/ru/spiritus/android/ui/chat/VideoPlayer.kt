package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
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
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.ui.applyVideoTransform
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
    private val texture = TextureView(context)
    private var player: MediaPlayer? = null
    private var prepared = false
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
        frame.addView(texture, FrameLayout.LayoutParams(MATCH, MATCH))
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = prepare(st)
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { player?.let { fit(it) } }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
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
                    val mp = player ?: return
                    if (fromUser && prepared && mp.duration > 0) runCatching { mp.seekTo((p / 1000f * mp.duration).toInt()) }
                    renderTime()
                }
                override fun onStartTrackingTouch(s: SeekBar) { userSeeking = true }
                override fun onStopTrackingTouch(s: SeekBar) { userSeeking = false }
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

    private fun prepare(st: SurfaceTexture) {
        if (player != null) return
        val mp = MediaPlayer()
        mp.setAudioAttributes(focus.audioAttributes())
        runCatching { mp.setDataSource(path); mp.setSurface(Surface(st)); mp.prepareAsync() }.onFailure { mp.release(); return }
        mp.setOnPreparedListener { prepared = true; fit(it); play() }
        mp.setOnCompletionListener { playBtn.setImageResource(R.drawable.ic_play); focus.abandon(); setControls(true) }
        player = mp
    }

    private fun fit(mp: MediaPlayer) {
        if (mp.videoWidth > 0 && mp.videoHeight > 0) applyVideoTransform(texture, mp.videoWidth, mp.videoHeight, texture.width, texture.height, false)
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

