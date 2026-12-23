package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chats.mediaPreview
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.topBar

/**
 * «Комментарии канала» (#253, для владельца и администраторов): все комментарии канала одной
 * лентой, сгруппированные по постам. Тап по посту — пост в канале, тап по комментарию — обсуждение
 * этого поста (там же ответ). Открытие помечает комментарии прочитанными.
 */
class ChannelCommentsScreen(private val chatId: String) : AppScreen() {
    override val dest: Dest get() = Dest.ChannelComments(chatId)

    private var chat: ChatResponse? = null
    /** Новые сверху. */
    private var comments: List<MessageResponse> = emptyList()
    private val posts = HashMap<String, MessageResponse>()
    private var cursor: String? = null
    private var loadingMore = false
    private var rows: List<Any> = emptyList()
    private lateinit var list: RecyclerView
    private lateinit var box: FrameLayout
    private lateinit var title: android.widget.TextView

    override fun build(): View = context.vbox {
        bg { it.bg }
        title = topBar(string(R.string.redesign_channel_comments), onBack = { close() }, divider = true)
        box = FrameLayout(context)
        addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f))
        list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = Rows()
            clipToPadding = false
            setPadding(0, 4.dp, 0, 8.dp)
            insetsPadding(bottom = true)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val last = (rv.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
                    if (last >= rows.size - 4) loadMore()
                }
            })
        }
        box.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(context.progress(), FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
    }

    private var started = false
    override fun onShown() {
        launch {
            if (!started) {
                started = true
                chat = runCatching { vm.repo.refreshChat(chatId) }.getOrNull() ?: vm.repo.cachedChatInfo(chatId)
            }
            load()
        }
    }

    private suspend fun load() {
        try {
            val page = vm.api.channelComments(chatId)
            page.posts.forEach { posts[it.id] = it }
            val fresh = page.items
            val oldest = fresh.lastOrNull()?.createdAt
            // Подгруженные страницы сохраняем, первая обновляется целиком.
            comments = if (oldest == null) fresh else fresh + comments.filter { it.createdAt < oldest }
            if (cursor == null) cursor = page.nextCursor
            render()
            if (page.unreadCount > 0) runCatching { vm.api.markChannelCommentsRead(chatId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (comments.isEmpty()) showEmpty(apiErrorText(context, e)) else app.toast(apiErrorText(context, e))
        }
    }

    private fun loadMore() {
        val c = cursor ?: return
        if (loadingMore) return
        loadingMore = true
        launch {
            try {
                val page = vm.api.channelComments(chatId, c)
                page.posts.forEach { posts[it.id] = it }
                comments = (comments + page.items).distinctBy { it.id }
                cursor = page.nextCursor
                render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.toast(apiErrorText(context, e))
            } finally {
                loadingMore = false
            }
        }
    }

    private fun showEmpty(text: String) {
        box.removeAllViews()
        box.addView(context.emptyState(text))
        box.addView(list.apply { visibility = View.GONE }, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        Theme.apply(box)
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun render() {
        chat?.title?.let { title.text = string(R.string.redesign_channel_comments) + " · " + it }
        rows = buildList {
            var post: String? = null
            for (m in comments) {
                val id = m.parentMessageId ?: continue
                if (id != post) { post = id; add(id) }
                add(m)
            }
        }
        if (rows.isEmpty()) { showEmpty(string(R.string.redesign_no_channel_comments)); return }
        if (box.childCount != 1 || box.getChildAt(0) !== list) { box.removeAllViews(); box.addView(list, FrameLayout.LayoutParams(MATCH, MATCH)) }
        list.visibility = View.VISIBLE
        list.adapter?.notifyDataSetChanged()
    }

    private fun text(m: MessageResponse): String = when {
        m.deleted -> string(R.string.chat_deleted_message)
        !m.body.isNullOrBlank() -> TextStyles.preview(m.body)
        else -> mediaPreview(context, m)
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) {
                context.vbox {
                    setPadding(16.dp, 10.dp, 16.dp, 10.dp)
                    addView(context.textView(string(R.string.redesign_post_open), Type.CaptionBold).apply { setTextColor(Theme.palette.link) })
                    addView(context.textView(null, Type.Preview).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(Theme.palette.text) })
                    background = rippleBg(roundRect(Theme.palette.soft, 12f.dp), 12f.dp)
                }.also { it.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(12.dp, 12.dp, 12.dp, 4.dp) } }
            } else {
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(16.dp, 8.dp, 16.dp, 8.dp)
                    background = rippleBg(null, 0f)
                    addView(AvatarView(context, 36.dp), LinearLayout.LayoutParams(36.dp, 36.dp))
                    addView(context.vbox {
                        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                        head.addView(context.textView(null, Type.Strong).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
                        head.addView(context.textView(null, Type.Caption).apply { setTextColor(Theme.palette.muted) })
                        addView(head)
                        addView(context.textView(null, Type.Body).apply { setTextColor(Theme.palette.text) })
                    }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = 12.dp })
                    layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
                }
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = rows[position]) {
                is String -> {
                    val col = holder.itemView as LinearLayout
                    (col.getChildAt(1) as android.widget.TextView).text = posts[item]?.let { text(it) } ?: string(R.string.reply_kind_message)
                    col.setOnClickListener { open(Dest.Chat(chatId, item)) }
                }
                is MessageResponse -> {
                    val row = holder.itemView as LinearLayout
                    val p = chat?.participants?.firstOrNull { it.userId == item.senderId }
                    val name = if (item.senderId == vm.selfUser.value?.id) string(R.string.chat_you) else p?.displayName ?: "…"
                    (row.getChildAt(0) as AvatarView).set(name, item.senderId ?: item.id, ru.spiritus.android.ui.Images.versioned(p?.avatarUrl?.let { vm.api.absoluteUrl(it) }, p?.updatedAt), scope)
                    val col = row.getChildAt(1) as LinearLayout
                    val head = col.getChildAt(0) as LinearLayout
                    (head.getChildAt(0) as android.widget.TextView).text = name
                    (head.getChildAt(1) as android.widget.TextView).text = formatChatListTime(item.createdAt, localeOf(context))
                    (col.getChildAt(1) as android.widget.TextView).text = text(item)
                    val postId = item.parentMessageId
                    row.setOnClickListener { if (postId != null) open(Dest.Comments(chatId, postId, posts[postId]?.let { text(it) })) }
                }
            }
        }
    }
}
