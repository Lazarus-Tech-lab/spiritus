package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha

/** #329: «Исполнитель - Трек.mp3» → (исполнитель, трек); без дефиса — (null, имя без расширения). */
fun trackTitle(fileName: String): Pair<String?, String> {
    val base = fileName.substringBeforeLast('.', fileName).replace('_', ' ').trim().ifEmpty { fileName }
    val parts = base.split(" - ", " — ", " – ", limit = 2)
    return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) parts[0].trim() to parts[1].trim() else null to base
}

/**
 * #329: музыка в сообщении — кнопка, название и исполнитель (из имени файла), время / прогресс, перемотка.
 * Играет общий [VoicePlayer]: доигрывает вне чата, в мини-плеере — название трека.
 */
class MusicView(context: Context, private val env: BubbleEnv) : LinearLayout(context) {
    private val button = FrameLayout(context)
    private val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }
    private val spinner = android.widget.ProgressBar(context)
    private val title: TextView = context.textView(null, Type.Strong).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val sub: TextView = context.textView(null, Type.Time)
    private val seek = SeekBar(context).apply { max = 1000; setPadding(0, 4.dp, 0, 4.dp) }
    private var att: AttachmentResponse? = null
    private var own = false
    private var unsubscribe: (() -> Unit)? = null
    var meta: (() -> VoicePlayer.Meta)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(button, LayoutParams(44.dp, 44.dp))
        button.addView(icon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        button.addView(spinner, FrameLayout.LayoutParams(24.dp, 24.dp, Gravity.CENTER))
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        addView(col, LayoutParams(200.dp, LayoutParams.WRAP_CONTENT).apply { marginStart = 12.dp })
        col.addView(title)
        col.addView(sub, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = 2.dp })
        col.addView(seek, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        button.setOnClickListener { att?.let { VoicePlayer.toggle(context, env.vm, it, env.secretKey, meta?.invoke() ?: VoicePlayer.Meta(null, trackTitle(it.fileName).second)) } }
        button.contentDescription = context.getString(R.string.music_play)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser && VoicePlayer.currentId == att?.id) VoicePlayer.seekTo((p / 1000f * VoicePlayer.durationMs).toInt())
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
    }

    fun bind(a: AttachmentResponse, isOwn: Boolean) {
        att = a; own = isOwn
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unsubscribe = VoicePlayer.observe { render() }
        render()
    }

    override fun onDetachedFromWindow() {
        unsubscribe?.invoke(); unsubscribe = null
        super.onDetachedFromWindow()
    }

    private fun render() {
        val a = att ?: return
        val p = Theme.palette
        val fg = if (own) p.onBubbleOut else p.onBubbleIn
        val accent = if (own) p.onBubbleOut else p.accent
        val current = VoicePlayer.currentId == a.id
        val playing = current && VoicePlayer.playing
        button.background = oval(accent)
        icon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(if (own) p.bubbleOut else p.onAccent)
        spinner.visibility = if (current && VoicePlayer.loading) View.VISIBLE else View.GONE
        spinner.indeterminateTintList = android.content.res.ColorStateList.valueOf(if (own) p.bubbleOut else p.onAccent)
        icon.visibility = if (current && VoicePlayer.loading) View.INVISIBLE else View.VISIBLE
        val (artist, track) = trackTitle(a.fileName)
        title.text = track
        title.setTextColor(fg)
        val dur = if (current && VoicePlayer.durationMs > 0) VoicePlayer.durationMs / 1000 else a.durationSec ?: 0
        sub.text = when {
            current -> "${formatDuration(VoicePlayer.positionMs / 1000).ifEmpty { "0:00" }} / ${formatDuration(dur).ifEmpty { "0:00" }}"
            else -> listOfNotNull(artist, formatDuration(dur).takeIf { it.isNotEmpty() }, ru.spiritus.android.ui.formatFileSize(a.sizeBytes)).joinToString(" · ")
        }
        sub.setTextColor(withAlpha(fg, 0.7f))
        seek.visibility = if (current) View.VISIBLE else View.GONE
        if (current && VoicePlayer.durationMs > 0) seek.progress = (VoicePlayer.positionMs * 1000L / VoicePlayer.durationMs).toInt()
        val tint = android.content.res.ColorStateList.valueOf(accent)
        seek.progressTintList = tint; seek.thumbTintList = tint
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(withAlpha(fg, 0.3f))
    }
}
