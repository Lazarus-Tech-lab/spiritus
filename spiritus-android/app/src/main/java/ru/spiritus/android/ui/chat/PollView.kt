package ru.spiritus.android.ui.chat

import android.content.Context
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.PollResponse
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha

/** #327: проценты по вариантам — округление так, чтобы сумма была 100 (метод наибольших остатков). */
fun pollPercents(votes: List<Long>): List<Int> {
    val total = votes.sum()
    if (total <= 0) return votes.map { 0 }
    val exact = votes.map { it * 100.0 / total }
    val floor = exact.map { it.toInt() }.toMutableList()
    var rest = 100 - floor.sum()
    exact.withIndex().sortedByDescending { it.value - it.value.toInt() }.forEach { if (rest > 0 && votes[it.index] > 0) { floor[it.index]++; rest-- } }
    return floor
}

/**
 * #327: опрос или список задач в пузыре. Опрос: до голоса — варианты (один ответ — голос по тапу, несколько — галочки
 * и «Голосовать»), после голоса или завершения — проценты с полосками и отметкой своего выбора. Список: пункты с
 * галочками, тап отмечает; внизу «N из M выполнено».
 */
class PollView(context: Context) : LinearLayout(context) {
    private val header: TextView = context.textView(null, Type.CaptionBold)
    private val question: TextView = context.textView(null, Type.Strong)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private val footer: TextView = context.textView(null, Type.Time)
    private val action: TextView = context.textView(null, Type.Strong).apply { gravity = Gravity.CENTER; setPadding(0, 8.dp, 0, 4.dp) }
    private var draft = mutableSetOf<String>()
    private var boundId: String? = null

    var onVote: ((MessageResponse, List<String>) -> Unit)? = null
    var onToggle: ((MessageResponse, String) -> Unit)? = null

    init {
        orientation = VERTICAL
        addView(header)
        addView(question, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = 2.dp; bottomMargin = 6.dp })
        addView(rows, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(footer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = 6.dp })
        addView(action, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun bind(m: MessageResponse, poll: PollResponse, own: Boolean) {
        if (boundId != m.id) { boundId = m.id; draft.clear() }
        val p = Theme.palette
        val fg = if (own) p.onBubbleOut else p.onBubbleIn
        val accent = if (own) p.onBubbleOut else p.accent
        val muted = withAlpha(fg, 0.7f)
        val checklist = poll.kind == "CHECKLIST"
        header.text = context.getString(when {
            checklist -> R.string.poll_checklist
            poll.closed -> R.string.poll_closed
            poll.anonymous -> R.string.poll_anonymous
            else -> R.string.poll_public
        })
        header.setTextColor(muted)
        question.text = poll.question
        question.setTextColor(fg)
        rows.removeAllViews()
        val voted = poll.options.any { it.chosen }
        val showResults = !checklist && (voted || poll.closed)
        val percents = pollPercents(poll.options.map { it.votes })
        val maxVotes = poll.options.maxOfOrNull { it.votes } ?: 0
        for ((i, o) in poll.options.withIndex()) {
            val row = FrameLayout(context)
            val line = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 7.dp, 0, 7.dp) }
            row.addView(line)
            when {
                checklist -> {
                    val done = o.doneBy != null
                    line.addView(mark(done, accent, fg, square = true), LayoutParams(20.dp, 20.dp))
                    line.addView(label(o.text, fg).apply {
                        paintFlags = if (done) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                        alpha = if (done) 0.6f else 1f
                    }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 10.dp })
                    if (!poll.closed) row.setOnClickListener { onToggle?.invoke(m, o.id) }
                }
                showResults -> {
                    line.addView(context.textView("${percents[i]}%", Type.CaptionBold).apply { setTextColor(fg); minWidth = 40.dp },
                        LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                    line.addView(label(o.text, fg), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 4.dp })
                    if (o.chosen) line.addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_check); imageTintList = android.content.res.ColorStateList.valueOf(accent)
                    }, LayoutParams(16.dp, 16.dp))
                    // полоска доли
                    // полоска доли: веса «процент / остаток» — ширина считается при обычной вёрстке
                    val track = LinearLayout(context).apply { orientation = HORIZONTAL }
                    val bar = View(context).apply { background = roundRect(if (o.votes == maxVotes && maxVotes > 0) accent else withAlpha(accent, 0.45f), 2f.dp) }
                    track.addView(bar, LayoutParams(0, 4.dp, percents[i].toFloat()).apply { if (o.votes > 0) minimumWidth = 4.dp })
                    track.addView(View(context), LayoutParams(0, 4.dp, (100 - percents[i]).toFloat()))
                    row.addView(track, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 4.dp, Gravity.BOTTOM).apply { leftMargin = 44.dp })
                    if (!poll.closed) row.setOnClickListener(null)
                }
                else -> {
                    val sel = o.id in draft
                    line.addView(mark(sel, accent, fg, square = poll.multiple), LayoutParams(20.dp, 20.dp))
                    line.addView(label(o.text, fg), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 10.dp })
                    row.setOnClickListener {
                        if (poll.multiple) { if (!draft.add(o.id)) draft.remove(o.id); bind(m, poll, own) }
                        else onVote?.invoke(m, listOf(o.id))
                    }
                }
            }
            rows.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        footer.text = if (checklist) context.getString(R.string.poll_done_of, poll.options.count { it.doneBy != null }, poll.options.size)
            else context.resources.getQuantityString(R.plurals.poll_votes, poll.voters.toInt(), poll.voters.toInt())
        footer.setTextColor(muted)
        val canSubmit = !checklist && !showResults && poll.multiple && !poll.closed
        action.visibility = if (canSubmit) View.VISIBLE else View.GONE
        action.text = context.getString(R.string.poll_vote)
        action.setTextColor(if (draft.isEmpty()) muted else accent)
        action.setOnClickListener { if (draft.isNotEmpty()) onVote?.invoke(m, draft.toList()) }
    }

    private fun label(t: String, color: Int) = context.textView(t, Type.Body).apply { setTextColor(color) }

    /** Кружок (один ответ) или квадрат (несколько / список) с отметкой. */
    private fun mark(on: Boolean, accent: Int, fg: Int, square: Boolean) = FrameLayout(context).apply {
        background = if (square) roundRect(if (on) accent else 0, 5f.dp, if (on) accent else withAlpha(fg, 0.5f), 2.dp)
            else if (on) oval(accent) else roundRect(0, 10f.dp, withAlpha(fg, 0.5f), 2.dp)
        if (on) addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_check)
            imageTintList = android.content.res.ColorStateList.valueOf(Theme.palette.onAccent)
        }, FrameLayout.LayoutParams(14.dp, 14.dp, Gravity.CENTER))
    }
}
