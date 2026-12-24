package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.themed

/**
 * #330: мини-плеер голосового — как в Telegram, полоса с паузой, именем, временем, скоростью и закрытием.
 * Видна, пока что-то играет (или на паузе), в том числе вне чата; тап по полосе — [onOpen] (чат голосового).
 * Прогресс — тонкая линия снизу.
 */
class VoicePlayerBar(context: Context, private val onOpen: (chatId: String) -> Unit) : FrameLayout(context) {
    private val play = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }
    private val title: TextView = context.textView(null, Type.RowTitle).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    private val sub: TextView = context.textView(null, Type.Subtitle)
    private val speed: TextView = context.textView(null, Type.CaptionBold).apply { gravity = Gravity.CENTER; setPadding(10.dp, 6.dp, 10.dp, 6.dp) }
    private val close = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }
    private val progress = View(context)
    private var unsubscribe: (() -> Unit)? = null

    init {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8.dp, 4.dp, 4.dp, 4.dp) }
        row.addView(play, LinearLayout.LayoutParams(40.dp, 40.dp))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(title); col.addView(sub)
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 8.dp })
        row.addView(speed)
        row.addView(close, LinearLayout.LayoutParams(40.dp, 40.dp))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 52.dp))
        addView(progress, LayoutParams(0, 2.dp, Gravity.BOTTOM or Gravity.START))
        play.setOnClickListener { VoicePlayer.togglePause() }
        speed.setOnClickListener { VoicePlayer.cycleSpeed() }
        close.setOnClickListener { VoicePlayer.stop() }
        close.contentDescription = context.getString(R.string.common_close)
        setOnClickListener { VoicePlayer.chatId?.let(onOpen) }
        themed { render() }
        visibility = View.GONE
    }

    /** #431: плеер скрыт (GONE) — layout не приходит, поэтому владельцу нужен отдельный сигнал, чтобы убрать отступ. */
    var onHidden: (() -> Unit)? = null

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView === this && visibility != VISIBLE) onHidden?.invoke()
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
        val p = Theme.palette
        val active = VoicePlayer.currentId != null
        visibility = if (active) View.VISIBLE else View.GONE
        if (!active) return
        setBackgroundColor(p.bg)
        play.setImageResource(if (VoicePlayer.playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.imageTintList = android.content.res.ColorStateList.valueOf(p.onAccent)
        play.background = oval(p.accent)
        title.text = VoicePlayer.title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.voice_bar_title)
        title.setTextColor(p.text)
        val dur = VoicePlayer.durationMs
        sub.text = formatDuration(VoicePlayer.positionMs / 1000) + if (dur > 0) " / " + formatDuration(dur / 1000) else ""
        sub.setTextColor(p.muted)
        val sp = VoicePlayer.speed
        speed.text = "×" + if (sp == 1f) "1" else if (sp == 1.5f) "1.5" else "2"
        speed.setTextColor(p.accent)
        close.setImageResource(R.drawable.ic_close)
        close.imageTintList = android.content.res.ColorStateList.valueOf(p.muted)
        progress.setBackgroundColor(p.accent)
        val w = width
        val lp = progress.layoutParams
        val target = if (dur > 0 && w > 0) (w.toLong() * VoicePlayer.positionMs / dur).toInt() else 0
        if (lp.width != target) { lp.width = target; progress.layoutParams = lp }
    }
}
