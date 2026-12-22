package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.cache.OutboxCodec
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.parseInstant
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/** Строка ленты. */
sealed interface TimelineItem {
    val key: String

    data object Older : TimelineItem { override val key = "older" }
    data class Day(val date: LocalDate) : TimelineItem { override val key get() = "day:$date" }
    data class Message(val msg: MessageResponse, val state: RowState) : TimelineItem { override val key get() = msg.id }
    data class Outbox(val row: OutboxEntry, val body: String?) : TimelineItem { override val key get() = "out:${row.id}" }
}

/** Лента для показа: разделители дней между сообщениями, индикатор догрузки, очередь исходящих внизу. */
internal fun timelineItems(
    messages: List<MessageResponse>, outbox: List<TimelineItem.Outbox>, older: Boolean, zone: ZoneId = ZoneId.systemDefault(),
    state: (MessageResponse) -> RowState = { RowState() },
): List<TimelineItem> = buildList {
    if (older) add(TimelineItem.Older)
    var day: LocalDate? = null
    for (m in messages) {
        val d = parseInstant(m.createdAt)?.atZone(zone)?.toLocalDate()
        if (d != null && d != day) { day = d; add(TimelineItem.Day(d)) }
        add(TimelineItem.Message(m, state(m)))
    }
    addAll(outbox)
}

class TimelineAdapter(
    private val host: RowHost,
    private val uploads: StateFlow<Map<String, Float>>? = null,
    private val onRetry: (OutboxEntry) -> Unit = {},
    private val onDrop: (OutboxEntry) -> Unit = {},
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    var items: List<TimelineItem> = emptyList()
        private set
    /** Перерисовать все строки при следующей доставке (сменились роли, ключ, режим выбора, ширина). */
    private var stamp: Any? = null

    fun submit(list: List<TimelineItem>, stamp: Any?) {
        val old = items
        val all = this.stamp != stamp
        this.stamp = stamp
        items = list
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = list.size
            override fun areItemsTheSame(a: Int, b: Int) = old[a].key == list[b].key
            override fun areContentsTheSame(a: Int, b: Int) = !all && old[a] == list[b]
            // Полезная нагрузка — перепривязка той же строки без пересоздания (видео не мигает).
            override fun getChangePayload(a: Int, b: Int): Any = Unit
        }, false).dispatchUpdatesTo(this)
    }

    fun indexOf(messageId: String): Int = items.indexOfFirst { it is TimelineItem.Message && it.msg.id == messageId }

    override fun getItemCount() = items.size
    override fun getItemViewType(position: Int) = when (items[position]) {
        TimelineItem.Older -> 0
        is TimelineItem.Day -> 1
        is TimelineItem.Message -> 2
        is TimelineItem.Outbox -> 3
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val v: View = when (viewType) {
            0 -> FrameLayout(c).apply { addView(c.progress(), FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER).apply { setMargins(0, 8.dp, 0, 8.dp) }) }
            1 -> FrameLayout(c).apply {
                addView(TextView(c).apply { includeFontPadding = false; textSize = 12f; pad(10.dp, 5.dp) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            }
            2 -> MessageRow(c, host)
            else -> OutboxRow(c)
        }
        v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val it = items[position]) {
            TimelineItem.Older -> Unit
            is TimelineItem.Day -> ((holder.itemView as FrameLayout).getChildAt(0) as TextView).apply {
                text = dayLabel(context, it.date)
                typeface = ru.spiritus.android.ui.kit.typefaceFor(600)
                setTextColor(Theme.palette.onChip)
                background = roundRect(Theme.palette.chip, 10f.dp)
            }
            is TimelineItem.Message -> (holder.itemView as MessageRow).bind(it.msg, it.state)
            is TimelineItem.Outbox -> (holder.itemView as OutboxRow).bind(it)
        }
    }

    /** Сообщение в очереди (#31): содержимое, прогресс загрузки, «отправляется» / «не отправлено» с повтором. */
    private inner class OutboxRow(context: Context) : LinearLayout(context) {
        private val content = FrameLayout(context)
        private lateinit var status: TextView
        private lateinit var retry: TextView
        private lateinit var drop: TextView
        private var bar: ProgressBar? = null
        private var item: TimelineItem.Outbox? = null
        private var job: Job? = null

        init {
            orientation = VERTICAL
            gravity = Gravity.END
            addView(content, LayoutParams(WRAP, WRAP))
            hbox(WRAP, WRAP) {
                status = text("", Type.Caption) { color { it.muted } }
                retry = text(context.getString(R.string.common_retry), Type.Chip) { pad(10.dp, 10.dp); color { it.link }; setOnClickListener { item?.let { onRetry(it.row) } } }
                drop = text("", Type.Chip) { pad(10.dp, 10.dp); color { it.link }; setOnClickListener { item?.let { onDrop(it.row) } } }
            }
        }

        fun bind(it: TimelineItem.Outbox) {
            val same = item?.row?.id == it.row.id && item?.row?.attachments == it.row.attachments && item?.body == it.body
            item = it
            val failed = it.row.status == "error"
            status.text = context.getString(if (failed) R.string.failed_not_sent else R.string.offline_sending)
            status.setTextColor(if (failed) Theme.palette.danger else Theme.palette.muted)
            retry.visible = failed
            drop.setText(if (failed) R.string.common_delete else R.string.common_cancel)
            if (!same) build(it)
            bar?.visible = !failed
        }

        private fun build(it: TimelineItem.Outbox) {
            content.removeAllViews()
            bar = null
            val p = Theme.palette
            val atts = runCatching { OutboxCodec.decode(it.row.attachments) }.getOrDefault(emptyList())
            val first = atts.firstOrNull()
            // У шифрованного файла остаётся открытая копия для превью.
            val raw = first?.let { a -> a.previewUri ?: a.uri.takeIf { !a.encrypted } }
            val uri = raw?.let { r -> if ("://" in r) Uri.parse(r) else Uri.fromFile(File(r)) }
            val b = MaxWidthColumn(context).apply {
                maxWidthPx = minOf(460.dp, (host.rowWidth * 0.78f).toInt())
                pad(12.dp, 8.dp)
                background = roundRect(p.bubbleOut, 18f.dp)
            }
            if (first != null && uri != null && first.contentType.startsWith("image/") && first.kind != "STICKER") {
                val iv = b.add(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipRound(12f.dp) }, 220.dp, 200.dp)
                host.scope.launch { withContext(Dispatchers.IO) { decodeSampled({ context.contentResolver.openInputStream(uri) }, 720) }?.let { bmp -> iv.setImageBitmap(bmp) } }
            } else if (first != null) b.hbox(WRAP, WRAP) {
                icon(if (first.kind == "VOICE") R.drawable.ic_mic else if (first.contentType.startsWith("video/")) R.drawable.ic_video else R.drawable.ic_file, 24.dp).imageTintList =
                    android.content.res.ColorStateList.valueOf(p.onBubbleOut)
                val label = when (first.kind) {
                    "VOICE" -> context.getString(R.string.reply_kind_voice)
                    "VIDEO_MESSAGE" -> context.getString(R.string.reply_kind_video_note)
                    else -> if (atts.size > 1) "${first.fileName} +${atts.size - 1}" else first.fileName
                }
                text(label, Type.Preview) { margins(start = 8.dp); maxLines = 2; setTextColor(p.onBubbleOut) }
            } else if (it.row.stickerId != null) b.text(context.getString(R.string.chat_preview_sticker), Type.Bubble) { setTextColor(p.onBubbleOut) }
            if (first != null) bar = b.add(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                isIndeterminate = true
                progressTintList = android.content.res.ColorStateList.valueOf(p.onBubbleOut)
                indeterminateTintList = progressTintList
            }, 200.dp, 6.dp) { margins(top = 6.dp) }
            if (!it.body.isNullOrBlank()) b.text(TextStyles.strip(it.body), Type.Bubble) { setTextColor(p.onBubbleOut); if (first != null) margins(top = 6.dp) }
            content.addView(b, FrameLayout.LayoutParams(WRAP, WRAP))
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            job?.cancel()
            job = host.scope.launch {
                uploads?.collect { m ->
                    val f = m[item?.row?.id]
                    bar?.let { it.isIndeterminate = f == null; if (f != null) it.progress = (f * 1000).toInt() }
                }
            }
        }
        override fun onDetachedFromWindow() { job?.cancel(); super.onDetachedFromWindow() }
    }
}

internal fun dayLabel(context: Context, d: LocalDate, today: LocalDate = LocalDate.now()): String {
    val locale = localeOf(context)
    return when {
        d == today -> context.getString(R.string.redesign_today)
        d == today.minusDays(1) -> context.getString(R.string.redesign_yesterday)
        d.year == today.year -> d.format(DateTimeFormatter.ofPattern("d MMMM", locale))
        else -> d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))
    }
}

/** Промежуток между строками ленты. */
class RowGap(private val gap: Int) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(out: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) { out.bottom = gap }
}
