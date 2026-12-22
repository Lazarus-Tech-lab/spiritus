package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.kit.Screen

/** Голосовое сообщение: точка «новое», play/pause, волна с перемоткой, время и скорость. */
@SuppressLint("ViewConstructor")
class VoiceView(context: Context, private val player: VoicePlayer, private val screen: Screen) : LinearLayout(context) {
    private var att: AttachmentResponse? = null
    private var key: ByteArray? = null
    private var mine = false
    private lateinit var dot: View
    private lateinit var play: ImageView
    private lateinit var spinner: ProgressBar
    private val wave = WaveformView(context)
    private lateinit var time: TextView
    private lateinit var speed: TextView
    private var stop: (() -> Unit)? = null

    init {
        gravity = Gravity.CENTER_VERTICAL
        frame(40.dp, 40.dp) {
            play = add(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }, 40.dp, 40.dp)
            spinner = ProgressBar(context)
            addView(spinner, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.CENTER))
        }
        play.setOnClickListener { att?.let { player.toggle(it, key) } }
        vbox {
            margins(start = 10.dp)
            add(wave, 150.dp, 26.dp)
            hbox {
                margins(top = 4.dp)
                time = text("", Type.Caption)
                dot = add(View(context), 7.dp, 7.dp) { margins(start = 6.dp) }
                dot.contentDescription = context.getString(R.string.voice_unplayed)
            }
        }
        speed = text("", Type.Chip) {
            margins(start = 8.dp)
            gravity = Gravity.CENTER
            minWidth = 34.dp
            minHeight = 26.dp
            setOnClickListener { player.cycleSpeed() }
        }
        wave.onSeek = { f -> att?.let { a -> if (player.currentId == a.id) player.seek(a.id, f) else player.toggle(a, key) } }
        themed { render() }
    }

    fun bind(att: AttachmentResponse, key: ByteArray?, mine: Boolean) {
        this.att = att
        this.key = key
        this.mine = mine
        wave.levels = WaveformCodec.decode(att.waveform) ?: WaveformCodec.placeholder(att.id)
        render()
    }

    private fun render() {
        val a = att ?: return
        val p = Theme.palette
        val fg = if (mine) p.onBubbleOut else p.accent
        val current = player.currentId == a.id
        play.background = oval(fg)
        play.imageTintList = ColorStateList.valueOf(if (mine) p.bubbleOut else p.onAccent)
        val playing = current && player.playing
        play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = context.getString(if (playing) R.string.chat_stop_voice else R.string.reply_kind_voice)
        val loading = player.loadingId == a.id
        spinner.visible = loading
        play.imageAlpha = if (loading) 0 else 255
        spinner.indeterminateTintList = play.imageTintList
        wave.activeColor = fg
        wave.inactiveColor = withAlpha(fg, 0.35f)
        wave.progress = if (current && player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f
        time.text = if (current) "${formatDurationRecording(player.positionMs / 1000)} / ${formatDurationRecording(player.durationMs / 1000)}" else formatDuration(a.durationSec)
        time.setTextColor(withAlpha(if (mine) p.onBubbleOut else p.onBubbleIn, 0.75f))
        dot.visible = !mine && !current && !VoicePlayedStore.isPlayed(context, a.id)
        dot.background = oval(fg)
        speed.visible = current
        speed.text = when (player.speed) { 1f -> "1×"; 1.5f -> "1.5×"; else -> "2×" }
        speed.setTextColor(fg)
        speed.background = roundRect(withAlpha(fg, 0.15f), 13f.dp)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); stop?.invoke(); stop = player.observe { render() }; render() }
    override fun onDetachedFromWindow() { stop?.invoke(); stop = null; super.onDetachedFromWindow() }
}
