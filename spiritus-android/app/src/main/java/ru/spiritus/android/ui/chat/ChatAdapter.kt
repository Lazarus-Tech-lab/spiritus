package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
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
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.cache.OutboxCodec
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.decodeSampled
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha

/** Строка ленты чата. */
sealed class ChatItem(val key: String) {
    class Date(val label: String) : ChatItem("d:$label")
    class Msg(val m: MessageResponse, val highlighted: Boolean, val selected: Boolean) : ChatItem(m.id)
    class Outbox(val e: OutboxEntry, val body: String?, val progress: Float?) : ChatItem("o:${e.id}")
    object Older : ChatItem("older")
    /** #679: полоска «Непрочитанные сообщения» перед первым непрочитанным. */
    object UnreadDivider : ChatItem("unread-divider")
}

/** Действия строк очереди исходящих (#31). */
interface OutboxActions {
    fun retry(id: String)
    fun delete(id: String)
    /** #259: удержание отправляемого — «Отменить отправку?» (кнопки под пузырём больше нет). */
    fun askCancel(id: String)
}

/**
 * Лента чата на RecyclerView (#253): разделители дней (плашка «Сегодня», макет §2.2), сообщения
 * ([MessageView]), строки очереди исходящих со статусом «Отправляется… / Не отправлено» и индикатор
 * подгрузки истории сверху.
 */
class ChatAdapter(
    private val env: BubbleEnv,
    private val actions: MessageActions,
    private val outboxActions: OutboxActions,
    private val bindState: (MessageResponse, ChatItem.Msg) -> MessageBindState,
) : ListAdapter<ChatItem, RecyclerView.ViewHolder>(DIFF) {

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is ChatItem.Date -> 0
        is ChatItem.Msg -> 1
        is ChatItem.Outbox -> 2
        ChatItem.Older -> 3
        ChatItem.UnreadDivider -> 4
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        val v: View = when (viewType) {
            0 -> FrameLayout(ctx).apply {
                setPadding(0, 8.dp, 0, 8.dp)
                addView(ctx.textView(null, Type.Chip).apply { setPadding(10.dp, 3.dp, 10.dp, 3.dp) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            }
            1 -> MessageView(ctx, env, actions)
            2 -> OutboxView(ctx, env, outboxActions)
            4 -> FrameLayout(ctx).apply {
                setPadding(0, 6.dp, 0, 6.dp)
                addView(ctx.textView(null, Type.Chip).apply { gravity = Gravity.CENTER; setPadding(12.dp, 5.dp, 12.dp, 5.dp) }, FrameLayout.LayoutParams(MATCH, WRAP))
            }
            else -> FrameLayout(ctx).apply {
                setPadding(0, 8.dp, 0, 8.dp)
                addView(ProgressBar(ctx).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Theme.palette.accent) }, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
            }
        }
        v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        return object : RecyclerView.ViewHolder(v) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val p = Theme.palette
        when (val item = getItem(position)) {
            is ChatItem.Date -> ((holder.itemView as FrameLayout).getChildAt(0) as TextView).apply {
                text = item.label
                setTextColor(p.onChip)
                background = roundRect(p.chip, 10f.dp)
            }
            is ChatItem.Msg -> (holder.itemView as MessageView).bind(item.m, bindState(item.m, item))
            is ChatItem.Outbox -> (holder.itemView as OutboxView).bind(item)
            ChatItem.Older -> {}
            ChatItem.UnreadDivider -> ((holder.itemView as FrameLayout).getChildAt(0) as TextView).apply {
                text = context.getString(R.string.chat_unread_divider)
                setTextColor(p.accent)
                setBackgroundColor(withAlpha(p.accent, 0.12f))
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ChatItem>() {
            override fun areItemsTheSame(a: ChatItem, b: ChatItem) = a.key == b.key
            override fun areContentsTheSame(a: ChatItem, b: ChatItem): Boolean = when {
                a is ChatItem.Msg && b is ChatItem.Msg -> a.m == b.m && a.highlighted == b.highlighted && a.selected == b.selected
                a is ChatItem.Outbox && b is ChatItem.Outbox -> a.e == b.e && a.progress == b.progress && a.body == b.body
                else -> a.key == b.key
            }
        }
    }
}

/**
 * Строка очереди исходящих (#31): свой пузырь с текстом или превью вложения, прогресс загрузки
 * и статус — «Отправляется… · Отмена» или «Не отправлено · Повторить · Удалить».
 */
@SuppressLint("ViewConstructor")
class OutboxView(context: Context, private val env: BubbleEnv, private val actions: OutboxActions) : LinearLayout(context) {
    private val bubble = LinearLayout(context).apply { orientation = VERTICAL }
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    // #259: текст и время — та же раскладка, что у обычного пузыря (BubbleTextLayout), вместо галочки — часики:
    // при замене на отправленное сообщение высота не меняется и лента не «подпрыгивает».
    private val textLayout = BubbleTextLayout(context)
    private val text: TextView get() = textLayout.body
    private val outboxText by lazy { MessageText(text, {}, null) }
    private val meta: TextView = context.textView(null, Type.Time)
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
    private val status: TextView = context.textView(null, Type.Caption)
    private val action1: TextView = context.textView(null, Type.CaptionBold)
    private val action2: TextView = context.textView(null, Type.CaptionBold)
    private var boundUri: String? = null
    private lateinit var statusRow: LinearLayout

    init {
        orientation = VERTICAL
        gravity = Gravity.END
        setPadding(12.dp, 3.dp, 12.dp, 3.dp)
        addView(bubble, LayoutParams(WRAP, WRAP))
        bubble.setPadding(12.dp, 8.dp, 12.dp, 8.dp)
        bubble.addView(image, LayoutParams(200.dp, 150.dp).apply { bottomMargin = 6.dp })
        textLayout.meta = meta
        bubble.addView(textLayout, LayoutParams(MATCH, WRAP))
        bubble.addView(bar, LayoutParams(MATCH, 4.dp).apply { topMargin = 6.dp })
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        statusRow = row
        row.addView(status)
        row.addView(action1, LayoutParams(WRAP, WRAP).apply { marginStart = 4.dp })
        row.addView(action2, LayoutParams(WRAP, WRAP))
        for (a in listOf(action1, action2)) a.setPadding(10.dp, 8.dp, 10.dp, 8.dp)
        addView(row, LayoutParams(WRAP, WRAP))
    }

    fun bind(item: ChatItem.Outbox) {
        val p = Theme.palette
        val e = item.e
        val atts = runCatching { OutboxCodec.decode(e.attachments) }.getOrDefault(emptyList())
        val first = atts.firstOrNull()
        val sending = e.status != OutboxEntry.STATUS_ERROR
        bubble.background = roundRect(p.bubbleOut, floatArrayOf(18f.dp, 18f.dp, 18f.dp, 18f.dp, 4f.dp, 4f.dp, 18f.dp, 18f.dp))
        bubble.alpha = 1f
        text.setTextColor(p.onBubbleOut)
        val raw = first?.let { it.previewUri ?: it.uri.takeIf { _ -> !it.encrypted } }
        val isImage = first?.contentType?.startsWith("image/") == true && raw != null
        image.visibility = if (isImage) View.VISIBLE else View.GONE
        if (isImage && raw != boundUri) {
            boundUri = raw
            image.setImageDrawable(null)
            val uri = if (raw!!.contains("://")) Uri.parse(raw) else Uri.fromFile(java.io.File(raw))
            env.scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeSampled({ context.contentResolver.openInputStream(uri) }, 600) }
                if (boundUri == raw) image.setImageBitmap(bmp)
            }
        }
        val label = when {
            !item.body.isNullOrBlank() -> item.body
            first != null && !isImage -> "📎 " + (if (atts.size > 1) "${first.fileName} +${atts.size - 1}" else first.fileName).ifBlank { context.getString(R.string.chat_attachment) }
            e.stickerId != null -> context.getString(R.string.chat_preview_sticker)
            else -> null
        }
        text.visibility = if (label != null) View.VISIBLE else View.GONE
        // #368: текст — как в отправленном пузыре (разметка, спойлер скрыт), а не сырой с маркерами
        if (label != null && label == item.body) outboxText.set(label, emptyList(), p, p.onBubbleOut) else text.text = label
        textLayout.maxWidthPx = ((resources.displayMetrics.widthPixels - 24.dp) * 0.78f).toInt() - 24.dp
        // Время отправки и часики (ошибка — без часиков, статус ниже).
        meta.text = ru.spiritus.android.ui.formatTimeOfDay(java.time.Instant.ofEpochMilli(e.createdAt).toString(), ru.spiritus.android.ui.localeOf(context))
        val metaColor = withAlpha(p.onBubbleOut, 0.7f)
        meta.setTextColor(metaColor)
        if (sending) {
            val d = context.getDrawable(R.drawable.ic_clock)!!.mutate().apply { setBounds(0, 0, 14.dp, 14.dp); setTint(metaColor) }
            meta.setCompoundDrawables(null, null, d, null); meta.compoundDrawablePadding = 3.dp
        } else meta.setCompoundDrawables(null, null, null, null)
        textLayout.visibility = if (label != null) View.VISIBLE else View.GONE
        // Строка статуса — только у неотправленного; у отправляемого отмена — по удержанию.
        statusRow.visibility = if (sending) View.GONE else View.VISIBLE
        bubble.setOnLongClickListener { if (sending) actions.askCancel(e.id); sending }
        val progress = item.progress
        bar.visibility = if (sending && progress != null) View.VISIBLE else View.GONE
        if (progress != null) bar.progress = (progress * 1000).toInt()
        bar.progressTintList = android.content.res.ColorStateList.valueOf(p.onBubbleOut)
        status.text = context.getString(if (sending) R.string.offline_sending else R.string.failed_not_sent)
        status.setTextColor(if (sending) p.muted else p.danger)
        action1.setTextColor(p.link); action2.setTextColor(p.danger)
        if (sending) {
            action1.text = context.getString(R.string.common_cancel)
            action1.setOnClickListener { actions.delete(e.id) }
            action2.visibility = View.GONE
        } else {
            action1.text = context.getString(R.string.common_retry)
            action1.setOnClickListener { actions.retry(e.id) }
            action2.visibility = View.VISIBLE
            action2.text = context.getString(R.string.common_delete)
            action2.setOnClickListener { actions.delete(e.id) }
        }
        bubble.setBackgroundColor(0)
        bubble.background = roundRect(p.bubbleOut, floatArrayOf(18f.dp, 18f.dp, 18f.dp, 18f.dp, 4f.dp, 4f.dp, 18f.dp, 18f.dp))
    }
}
