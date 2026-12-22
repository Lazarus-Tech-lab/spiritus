package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import ru.spiritus.android.R
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.formatFullDateTime
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.ChipRow

/**
 * Вложения чата: Медиа / Файлы / Ссылки / Голосовые. Один список с шапкой ([setHeader], профиль
 * собеседника) и сеткой в три колонки. Используется в профиле, отдельным экраном и правой панелью планшета.
 */
class AttachmentsView(private val screen: AppScreen, private val chatId: () -> String?) {
    private enum class Tab(val api: String?, val label: Int) {
        MEDIA("MEDIA", R.string.chat_filter_media),
        FILES("DOCUMENTS", R.string.chat_filter_documents),
        LINKS("LINKS", R.string.chat_filter_links),
        VOICE(null, R.string.media_voice_tab),
    }

    private sealed interface Item {
        data class Media(val att: AttachmentResponse) : Item
        data class FileRow(val msg: MessageResponse, val att: AttachmentResponse) : Item
        data class Voice(val msg: MessageResponse, val att: AttachmentResponse) : Item
        data class Link(val msg: MessageResponse, val url: String, val text: String) : Item
        /** Загрузка / пусто / ошибка — одной строкой под вкладками. */
        data class Status(val error: String?, val loading: Boolean) : Item
    }

    private val context = screen.context
    private val vm = screen.vm
    private val player = VoicePlayer(context, vm, screen.scope)
    private var header: View? = null
    private var tab = Tab.MEDIA
    private var items: List<Item> = listOf(Item.Status(null, true))
    private var oldest: String? = null
    private var ended = false
    private var job: Job? = null
    private val adapter = Adapter()
    private val tabs = FrameLayout(context).apply {
        pad(16.dp, 12.dp, 16.dp, 4.dp)
        addView(ChipRow(context, Tab.entries.map { context.getString(it.label) }, 0) { tab = Tab.entries[it]; reload() }, FrameLayout.LayoutParams(MATCH, WRAP))
    }

    val view: RecyclerView = RecyclerView(context).apply {
        val lm = GridLayoutManager(context, 3)
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (itemAt(position) is Item.Media) 1 else 3
        }
        layoutManager = lm
        itemAnimator = null
        adapter = this@AttachmentsView.adapter
        clipToPadding = false
        setPadding(0, 0, 0, 16.dp)
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !ended && job?.isActive != true && lm.findLastVisibleItemPosition() >= this@AttachmentsView.adapter.itemCount - 9) rv.post { loadMore() }
            }
        })
    }

    init { screen.onDispose { player.stop() } }

    @SuppressLint("NotifyDataSetChanged")
    fun setHeader(v: View) { header = v; adapter.notifyDataSetChanged() }

    private val fixed: List<View> get() = listOfNotNull(header, tabs)
    private fun itemAt(position: Int): Item? = items.getOrNull(position - fixed.size)

    @SuppressLint("NotifyDataSetChanged")
    private fun show(list: List<Item>) {
        items = list
        // Шапка и вкладки не перестраиваются — фокус и прокрутка сохраняются.
        adapter.notifyDataSetChanged()
    }

    fun reload() {
        job?.cancel()
        player.stop()
        oldest = null
        ended = false
        show(listOf(Item.Status(null, true)))
        loadMore()
    }

    private fun loadMore() {
        val id = chatId()
        if (id == null) { ended = true; show(listOf(Item.Status(null, false))); return }
        if (job?.isActive == true) return
        val t = tab
        job = screen.launch {
            try {
                val loaded = items.filter { it !is Item.Status }.toMutableList()
                val before = loaded.size
                // Голосовые сервер отдельно не отдаёт — листаем историю, пока не наберётся порция.
                do {
                    val page = vm.api.history(id, before = oldest, type = t.api, limit = PAGE)
                    oldest = page.minOfOrNull { it.createdAt } ?: oldest
                    ended = page.size < PAGE
                    loaded += page.sortedByDescending { it.createdAt }.filter { !it.deleted }.flatMap { rows(t, it) }
                } while (t == Tab.VOICE && !ended && loaded.size - before < 10)
                show(loaded.distinct().ifEmpty { listOf(Item.Status(null, false)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ended = true
                if (items.all { it is Item.Status }) show(listOf(Item.Status(apiErrorText(context, e), false)))
            }
        }
    }

    private fun rows(t: Tab, m: MessageResponse): List<Item> = when (t) {
        Tab.MEDIA -> m.attachments.filter { !it.isSticker && (it.isImage || it.isVideo) }.map { Item.Media(it) }
        Tab.FILES -> m.attachments.filter { !it.isSticker && !it.isVoice }.map { Item.FileRow(m, it) }
        Tab.VOICE -> m.attachments.filter { it.isVoice }.map { Item.Voice(m, it) }
        Tab.LINKS -> if (m.nonce != null) emptyList() else TextStyles.parse(m.body.orEmpty()).let { p ->
            p.links.mapNotNull { l -> l.url?.let { Item.Link(m, it, p.plain.replace('\n', ' ').take(160)) } }
        }
    }

    private val key: ByteArray? get() = chatId()?.let { id -> vm.currentServer.value?.id?.let { SecretSession(vm.sessions, it).sessionKey(id) } }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = fixed.size + items.size
        override fun getItemViewType(position: Int): Int = if (position < fixed.size) position + (if (header == null) 1 else 0) else when (itemAt(position)) {
            is Item.Media -> 10
            is Item.FileRow, is Item.Link -> 11
            is Item.Voice -> 12
            else -> 13
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
            0, 1 -> object : RecyclerView.ViewHolder((if (viewType == 0) header!! else tabs).also { (it.parent as? ViewGroup)?.removeView(it); it.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }) {}
            10 -> MediaHolder(SquareFrame(context))
            11 -> RowHolder(LinearLayout(context))
            else -> object : RecyclerView.ViewHolder(FrameLayout(context).apply { layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = itemAt(position)) {
                is Item.Media -> (holder as MediaHolder).bind(item.att)
                is Item.FileRow -> (holder as RowHolder).bind(
                    R.drawable.ic_file, item.att.fileName, "${formatFileSize(item.att.sizeBytes)} · ${formatFullDateTime(item.msg.createdAt, localeOf(context))}",
                ) { downloadAndOpen(context, vm, item.att, key) }
                is Item.Link -> (holder as RowHolder).bind(R.drawable.ic_link, item.url, item.text) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                is Item.Voice -> (holder.itemView as FrameLayout).apply {
                    removeAllViews()
                    val v = item
                    addView(context.vbox {
                        pad(16.dp, 8.dp)
                        add(VoiceView(context, player, screen).also { it.bind(v.att, key, mine = false) }, WRAP, WRAP)
                        text(formatFullDateTime(v.msg.createdAt, localeOf(context)), Type.Caption) { color { it.muted }; margins(top = 4.dp) }
                    }, FrameLayout.LayoutParams(MATCH, WRAP))
                }
                is Item.Status -> (holder.itemView as FrameLayout).apply {
                    removeAllViews()
                    val v = if (item.loading) context.progress() else if (item.error != null) context.emptyState(item.error, context.getString(R.string.common_retry)) { reload() }
                    else context.emptyState(context.getString(R.string.chat_no_results))
                    addView(v, FrameLayout.LayoutParams(if (item.loading) 40.dp else MATCH, WRAP, Gravity.CENTER).apply { setMargins(0, 32.dp, 0, 32.dp) })
                }
                null -> Unit
            }
        }
    }

    private inner class MediaHolder(val frame: FrameLayout) : RecyclerView.ViewHolder(frame) {
        init { frame.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(2.dp, 2.dp, 2.dp, 2.dp) } }

        fun bind(att: AttachmentResponse) {
            frame.removeAllViews()
            if (att.isImage) {
                frame.addView(PhotoView(context, crop = true).apply {
                    clipRound(8f.dp)
                    bind(att, key, screen.scope, onClick = {
                        val images = items.filterIsInstance<Item.Media>().map { it.att }.filter { it.isImage }
                        MediaViewer.show(screen, images, images.indexOfFirst { it.id == att.id }, key)
                    }, onLong = null)
                }, FrameLayout.LayoutParams(MATCH, MATCH))
            } else frame.addView(VideoCell(att), FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    /** Видео в сетке: первый кадр (если ролик уже скачан), длительность; тап — открыть. */
    private fun VideoCell(att: AttachmentResponse): View = FrameLayout(context).apply {
        setBackgroundColor(0xFF1B1D27.toInt())
        clipRound(8f.dp)
        val poster = add(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, MATCH, MATCH)
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_play)
            imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        }, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
        addView(TextView(context).apply {
            text = formatDuration(att.durationSec)
            setTextColor(android.graphics.Color.WHITE)
            textSize = 12f
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(6.dp, 6.dp, 6.dp, 6.dp) })
        contentDescription = context.getString(R.string.reply_kind_video)
        setOnClickListener { downloadAndOpen(context, vm, att, key) }
        if (isAttachmentCached(context, att.id)) screen.launch {
            runCatching { downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.mp4", key) }.getOrNull()
                ?.let { videoPoster(context, att.id, it) }?.let { poster.setImageBitmap(it) }
        }
    }

    private inner class RowHolder(val row: LinearLayout) : RecyclerView.ViewHolder(row) {
        private val icon: ImageView
        private val title: TextView
        private val sub: TextView
        private var action: () -> Unit = {}

        init {
            row.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            row.gravity = Gravity.CENTER_VERTICAL
            row.pad(16.dp, 10.dp)
            row.clickable(0f) { action() }
            icon = row.icon(R.drawable.ic_file, 28.dp, { it.link })
            lateinit var t: TextView
            lateinit var s: TextView
            row.vbox(0, WRAP) {
                weight = 1f
                margins(start = 14.dp)
                t = text("", Type.Preview) { singleLine(); color { it.text } }
                s = text("", Type.Caption) { singleLine(); color { it.muted }; margins(top = 3.dp) }
            }
            title = t
            sub = s
        }

        fun bind(res: Int, t: String, s: String, onClick: () -> Unit) {
            icon.setImageResource(res)
            title.text = t
            sub.text = s
            action = onClick
        }
    }

    private companion object { const val PAGE = 60 }
}

/** Квадратная ячейка сетки. */
class SquareFrame(context: android.content.Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY))
}
