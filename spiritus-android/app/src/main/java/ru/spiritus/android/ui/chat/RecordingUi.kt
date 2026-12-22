package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/**
 * Кнопка записи: удержание — запись, свайп влево — отмена, вверх — замок, короткий тап меняет
 * режим «голос ⇄ кружок». Потерянный жест (CANCEL) — отмена записи.
 */
@SuppressLint("ViewConstructor")
class RecordButton(context: Context, private val events: Events) : ImageView(context) {
    interface Events {
        /** Удержание началось; false — записи не будет (нет разрешения). */
        fun onHold(): Boolean
        fun onRelease()
        fun onCancel()
        fun onLock()
        fun onSwitchMode()
        /** Палец в зоне отмены. */
        fun onCancelZone(inside: Boolean)
    }

    var video = false
        set(v) {
            field = v
            setImageResource(if (v) R.drawable.ic_video_note else R.drawable.ic_mic)
            contentDescription = context.getString(if (v) R.string.record_hold_video_hint else R.string.record_hold_voice_hint)
        }
    private var downX = 0f
    private var downY = 0f
    private var holding = false
    private var done = true
    private var cancelZone = false
    private val hold = Runnable {
        if (done) return@Runnable
        if (events.onHold()) {
            holding = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            animate().scaleX(1.35f).scaleY(1.35f).setDuration(120).start()
        } else done = true
    }

    init {
        video = false
        scaleType = ScaleType.CENTER
        themed { p -> background = oval(p.brand); imageTintList = android.content.res.ColorStateList.valueOf(p.onBrand) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = e.rawX; downY = e.rawY
                done = false; holding = false; cancelZone = false
                postDelayed(hold, 250)
            }
            MotionEvent.ACTION_MOVE -> if (holding && !done) {
                val inside = e.rawX - downX < -100.dp
                if (inside != cancelZone) { cancelZone = inside; events.onCancelZone(inside) }
                if (!inside && e.rawY - downY < -100.dp) { finish(); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); events.onLock() }
            }
            MotionEvent.ACTION_UP -> if (!done) {
                val was = holding
                val cancel = cancelZone
                finish()
                if (!was) { performClick() } else if (cancel) events.onCancel() else events.onRelease()
            }
            MotionEvent.ACTION_CANCEL -> if (!done) { val was = holding; finish(); if (was) events.onCancel() }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); events.onSwitchMode(); return true }

    private fun finish() {
        done = true
        holding = false
        removeCallbacks(hold)
        animate().scaleX(1f).scaleY(1f).setDuration(120).start()
    }

    override fun onDetachedFromWindow() { removeCallbacks(hold); super.onDetachedFromWindow() }
}

/** Панель голосового на месте поля ввода: удержание, замок (пауза, волна) и предпрослушивание с обрезкой. */
@SuppressLint("ViewConstructor")
class VoicePanel(context: Context, private val voice: VoiceRecorderState, private val onAskDiscard: () -> Unit) : FrameLayout(context) {
    var cancelZone = false
        set(v) { field = v; render() }
    private var shown = ""
    private var time: TextView? = null
    private var hint: TextView? = null
    private var wave: WaveformView? = null
    private var trim: TrimWaveformView? = null
    private var toggle: ImageView? = null

    fun render() {
        if (voice.state != shown) { shown = voice.state; build() }
        val clock = formatDurationRecording(voice.sec)
        when (shown) {
            "holding", "locked" -> {
                time?.text = clock
                wave?.levels = voice.levels
                hint?.text = context.getString(if (cancelZone) R.string.chat_cancel_voice else R.string.record_swipe_cancel)
                hint?.setTextColor(if (cancelZone) Theme.palette.danger else Theme.palette.muted)
                toggle?.setImageResource(if (voice.paused) R.drawable.ic_mic else R.drawable.ic_pause)
            }
            "preview" -> {
                toggle?.setImageResource(if (voice.previewPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                trim?.levels = voice.levels
                val from = (voice.trimStart * voice.sec).toInt()
                val to = (voice.trimEnd * voice.sec).toInt()
                time?.text = if (voice.previewPlaying) formatDurationRecording(voice.previewPosMs / 1000) else formatDurationRecording((to - from).coerceAtLeast(0))
            }
        }
    }

    private fun build() {
        removeAllViews()
        time = null; hint = null; wave = null; trim = null; toggle = null
        if (shown == "idle") return
        val row = hbox(MATCH, 48.dp) { themed { p -> background = roundRect(p.bg, 24f.dp) } }
        when (shown) {
            "holding" -> row.apply {
                pad(16.dp, 0)
                add(RecordingDotView(context), 10.dp, 10.dp)
                time = text("0:00", Type.Strong) { margins(start = 8.dp) }
                add(WaveformView(context, alignEnd = true), 0, 24.dp) { weight = 1f; margins(12.dp, 0, 12.dp, 0); themed { activeColor = it.accent; inactiveColor = it.accent }; wave = this }
                hint = text("", Type.Caption)
            }
            "locked" -> row.apply {
                iconButton(R.drawable.ic_trash, context.getString(R.string.common_delete), { it.danger }) { onAskDiscard() }
                add(RecordingDotView(context), 10.dp, 10.dp)
                time = text("0:00", Type.Strong) { margins(start = 8.dp) }
                add(WaveformView(context, alignEnd = true), 0, 24.dp) { weight = 1f; margins(10.dp, 0, 4.dp, 0); themed { activeColor = it.accent; inactiveColor = it.accent }; wave = this }
                toggle = iconButton(R.drawable.ic_pause, context.getString(R.string.chat_stop_voice), { it.link }) { voice.togglePause() }
            }
            "preview" -> row.apply {
                iconButton(R.drawable.ic_trash, context.getString(R.string.common_delete), { it.danger }) { onAskDiscard() }
                toggle = iconButton(R.drawable.ic_play, context.getString(R.string.reply_kind_voice), { it.link }) { voice.togglePreviewPlay() }
                add(TrimWaveformView(context), 0, 40.dp) {
                    weight = 1f
                    trim = this
                    start = voice.trimStart
                    end = voice.trimEnd
                    onTrim = { a, b -> voice.trimStart = a; voice.trimEnd = b }
                }
                time = text("0:00", Type.Caption) { margins(8.dp, 0, 14.dp, 0) }
            }
        }
        Theme.apply(this)
    }
}

/**
 * Полноэкранный оверлей кружка (#14): круг с камерой и ободом-таймером, замок, предпросмотр с
 * перемоткой, «Пересъёмка» и «Отправить». Поверх всего чата, касания ленты не проходят.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class VideoNoteOverlay(context: Context, private val video: VideoNoteRecorderState, private val scope: CoroutineScope) : FrameLayout(context) {
    private val size = minOf(280.dp, (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 0.78f).toInt())
    private val circle = FrameLayout(context).apply { setBackgroundColor(Color.BLACK); clipRound(1000f.dp) }
    private val ring = TimerRing(context)
    private val timer: TextView
    private val actions: LinearLayout
    private val hint: TextView
    private val seek = SeekBar(context)
    private var shown = "idle"
    private var texture: PlayerTexture? = null
    private var ticker: Job? = null
    var cancelZone = false
        set(v) { field = v; render() }

    init {
        setBackgroundColor(0x9E000000.toInt())
        isClickable = true
        val col = context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            insetsPadding(top = true, bottom = true)
        }
        addView(col, LayoutParams(MATCH, MATCH))
        timer = col.text("", Type.Strong) { color { Color.WHITE }; margins(top = 72.dp) }
        val holder = FrameLayout(context)
        holder.addView(circle, LayoutParams(size, size, Gravity.CENTER))
        holder.addView(ring, LayoutParams(size + 12.dp, size + 12.dp, Gravity.CENTER))
        col.add(holder, size + 12.dp, size + 12.dp) { margins(top = 20.dp) }
        seek.max = 1000
        seek.progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        seek.thumbTintList = seek.progressTintList
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x66FFFFFF)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) texture?.player?.let { p -> runCatching { p.seekTo((value / 1000f * p.duration).toInt()) } }
            }
            override fun onStartTrackingTouch(s: SeekBar) = Unit
            override fun onStopTrackingTouch(s: SeekBar) = Unit
        })
        col.add(seek, size, 40.dp) { margins(top = 12.dp) }
        hint = col.text("", Type.Preview) { color { Color.WHITE }; gravity = Gravity.CENTER; margins(16.dp, 16.dp, 16.dp, 0) }
        col.add(View(context), 1, 0) { weight = 1f }
        actions = col.hbox(WRAP, WRAP) { gravity = Gravity.CENTER; margins(0, 0, 0, 24.dp) }
        // Щипок — зум камеры (#177).
        val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { video.pinchZoom(d.scaleFactor); return true }
        })
        circle.setOnTouchListener { _, e -> pinch.onTouchEvent(e); true }
    }

    fun render() {
        val st = video.state
        visible = st != "idle"
        if (st != shown) { shown = st; build() }
        val max = MAX_VIDEO_NOTE_SEC
        timer.text = if (st == "preview") formatDurationRecording(video.sec) else "● ${formatDurationRecording(video.sec)} / ${formatDurationRecording(max)}"
        ring.fraction = if (st == "preview") 0f else video.sec.toFloat() / max
        hint.visible = st == "holding"
        hint.text = if (cancelZone) context.getString(R.string.video_discard) else context.getString(R.string.record_swipe_cancel) + "\n" + context.getString(R.string.record_swipe_lock)
    }

    private fun build() {
        ticker?.cancel()
        circle.removeAllViews()
        texture = null
        actions.removeAllViews()
        seek.visibility = if (shown == "preview") View.VISIBLE else View.INVISIBLE
        when (shown) {
            "holding", "locked" -> {
                (video.previewView.parent as? FrameLayout)?.removeView(video.previewView)
                circle.addView(video.previewView, LayoutParams(MATCH, MATCH))
                if (shown == "locked") {
                    action(R.drawable.ic_trash, R.string.video_discard) { video.discard() }
                    action(R.drawable.ic_flip_camera, R.string.video_switch_camera) { video.switchCamera() }
                    action(R.drawable.ic_stop, R.string.video_record_stop) { video.enterPreview() }
                    action(R.drawable.ic_send, R.string.video_send) { video.finishSend() }
                }
            }
            "preview" -> {
                video.file?.let { f ->
                    val t = PlayerTexture(context, f, crop = true, loop = true, onReady = { it.start() }, onError = {})
                    texture = t
                    circle.addView(t, LayoutParams(MATCH, MATCH))
                    ticker = scope.launch {
                        while (isActive) {
                            t.player?.let { p -> runCatching { if (!seek.isPressed && p.duration > 0) seek.progress = p.currentPosition * 1000 / p.duration } }
                            delay(100)
                        }
                    }
                }
                action(R.drawable.ic_trash, R.string.video_discard) { video.discard() }
                action(R.drawable.ic_camera, R.string.video_reshoot) { video.reshoot() }
                action(R.drawable.ic_send, R.string.video_send) { video.sendPreview() }
            }
        }
        Theme.apply(actions)
    }

    private fun action(icon: Int, label: Int, onClick: () -> Unit) = actions.vbox(84.dp, WRAP) {
        gravity = Gravity.CENTER_HORIZONTAL
        add(ImageView(context).apply {
            setImageResource(icon)
            scaleType = ImageView.ScaleType.CENTER
            background = oval(0x59FFFFFF)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        }, 56.dp, 56.dp)
        text(context.getString(label), Type.Caption) { color { Color.WHITE }; gravity = Gravity.CENTER; margins(top = 6.dp) }
        setOnClickListener { onClick() }
    }
}

/** Красный обод-таймер вокруг кружка записи. */
private class TimerRing(context: Context) : View(context) {
    var fraction = 0f
        set(v) { if (field != v) { field = v; invalidate() } }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f.dp; strokeCap = Paint.Cap.ROUND }

    override fun onDraw(canvas: Canvas) {
        val i = 2f.dp
        paint.color = 0x40FFFFFF
        canvas.drawOval(i, i, width - i, height - i, paint)
        paint.color = 0xFFE5484D.toInt()
        canvas.drawArc(i, i, width - i, height - i, -90f, 360f * fraction, false, paint)
    }
}
