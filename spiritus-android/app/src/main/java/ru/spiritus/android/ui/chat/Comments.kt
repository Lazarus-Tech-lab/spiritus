package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.MAX_MESSAGE_LENGTH
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.splitMessage
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chats.mediaPreview
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.page

/** Текст поста для цитаты: без разметки, у медиа без подписи — «Фото», «Видео»… */
private fun postText(context: Context, m: MessageResponse): String = when {
    m.deleted -> context.getString(R.string.chat_deleted_message)
    !m.body.isNullOrBlank() -> TextStyles.strip(m.body)
    else -> mediaPreview(context, m)
}

/** Цитата поста: полоска 3 dp слева на фоне soft (макет §2.8). */
@SuppressLint("ViewConstructor")
private class PostQuote(context: Context, title: CharSequence?) : LinearLayout(context) {
    private val body: TextView

    init {
        orientation = HORIZONTAL
        themed { p -> background = roundRect(p.soft, 8f.dp) }
        clipRound(8f.dp)
        add(View(context), 3.dp, MATCH) { bg { it.brand } }
        val col = vbox(0, WRAP) { weight = 1f; pad(12.dp, 8.dp) }
        if (title != null) col.text(title, Type.CaptionBold) { color { it.link }; margins(bottom = 3.dp) }
        body = col.text("", Type.Preview, MATCH) { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
    }

    fun bind(s: CharSequence) { body.text = s }
}

/**
 * Комментарии к посту: цитата поста, лента и поле ввода. Живёт на отдельном экране (телефон)
 * и в правой панели чата (планшет); [destroy] снимает подписки.
 */
class CommentsPane(
    override val screen: AppScreen, private val chatId: String, private val postId: String, preview: String?,
    /** Не null — панель планшета: свой заголовок с крестиком. */
    private val onClose: (() -> Unit)?,
) : RowHost {
    private val context = screen.context
    override val vm: MainViewModel = screen.vm
    override val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob(screen.scope.coroutineContext[Job]))
    override val player = VoicePlayer(context, vm, scope)
    override var chat: ChatResponse? = null
    override val selfId: String? get() = vm.selfUser.value?.id
    override val secretKey: ByteArray? get() = null
    override val rowWidth: Int get() = list.width - list.paddingLeft - list.paddingRight

    private var comments: List<MessageResponse> = emptyList()
    private var cursor: String? = null
    private var fallback = false
    private var loaded = false
    private var loadingMore = false
    private val adapter = TimelineAdapter(this)
    private val list = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        itemAnimator = null
        clipToPadding = false
        clipChildren = false
        pad(12.dp)
        addItemDecoration(RowGap(6.dp))
        adapter = this@CommentsPane.adapter
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if ((rv.layoutManager as LinearLayoutManager).findLastVisibleItemPosition() >= this@CommentsPane.adapter.itemCount - 3) loadMore()
            }
        })
        addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) post { render() } }
    }
    private val state = StateFrame(context, list)
    private lateinit var composer: ComposerBar
    private lateinit var disabled: TextView

    val view: View = context.vbox {
        if (onClose != null) {
            bg { it.bg }
            insetsPadding(top = true, bottom = true, start = false, ime = true)
            sidePanelHeader(context.getString(R.string.chat_comments)) { onClose.invoke() }
        }
        if (!preview.isNullOrBlank()) add(PostQuote(context, null), MATCH, WRAP) { margins(16.dp, 8.dp, 16.dp, 8.dp); bind(TextStyles.strip(preview)) }
        add(state, MATCH, 0) { weight = 1f; bg { it.chatBg } }
        composer = add(ComposerBar(screen, context.getString(R.string.redesign_comment_hint)) { send() }, MATCH, WRAP) { bg { it.chatBg } }
        disabled = text(context.getString(R.string.chat_comments_disabled), Type.Preview, MATCH) { gravity = Gravity.CENTER; pad(16.dp, 16.dp); color { it.muted }; visible = false }
    }

    init {
        state.loading()
        scope.launch { load() }
        scope.launch {
            SseHub.events.collect { e ->
                // Чужие комментарии приходят уведомлением, свои с другого устройства — событием (#48).
                if (e is SseHub.SseEvent.Notification && e.payload.chatId == chatId) load()
                else if (e is SseHub.SseEvent.Chat && e.payload.chatId == chatId && e.payload.type in REFRESH) load()
            }
        }
    }

    fun destroy() { player.stop(); scope.cancel() }

    private suspend fun load() {
        try {
            chat = runCatching { vm.api.chat(chatId) }.getOrNull() ?: chat
            try {
                val page = vm.api.comments(chatId, postId, null, 50)
                // Уже подгруженные страницы сохраняем, первую обновляем.
                val fresh = page.items.associateBy { it.id }
                val firstTime = !loaded
                comments = if (firstTime) page.items else (comments.map { fresh[it.id] ?: it } + page.items).distinctBy { it.id }.sortedBy { it.createdAt }
                if (firstTime) cursor = page.nextCursor
                fallback = false
                // Новые комментарии — в конце ленты; если она длиннее страницы, дочитать хвост.
                if (!firstTime && cursor == null && page.nextCursor != null) { cursor = page.nextCursor; loadMore() }
            } catch (e: ApiException) {
                if (e.status !in 500..599) throw e
                comments = fromHistory()
                cursor = null
                fallback = true
            }
            loaded = true
            vm.api.markCommentsRead(chatId, postId)
            render()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (loaded) return
            state.error(apiErrorText(context, e)) { state.loading(); scope.launch { load() } }
        }
    }

    /** Старый сервер отвечает ошибкой на список комментариев — собираем их из истории канала. */
    private suspend fun fromHistory(): List<MessageResponse> {
        val out = ArrayList<MessageResponse>()
        var before: String? = null
        for (i in 0 until 5) {
            val raw = vm.api.history(chatId, before = before, limit = 100)
            out += raw.filter { it.parentMessageId == postId }
            if (raw.size < 100) break
            before = raw.first().createdAt
        }
        return out.distinctBy { it.id }.sortedWith(compareBy({ it.createdAt }, { it.id }))
    }

    private fun loadMore() {
        val c = cursor ?: return
        if (loadingMore || fallback) return
        loadingMore = true
        scope.launch {
            try {
                val page = vm.api.comments(chatId, postId, c, 50)
                comments = (comments + page.items).distinctBy { it.id }
                cursor = page.nextCursor
                render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                screen.app.toast(apiErrorText(context, e))
            } finally {
                loadingMore = false
            }
        }
    }

    private fun render() {
        if (!loaded) return
        adapter.submit(timelineItems(comments, emptyList(), older = false), listOf(rowWidth, chat?.participants, selfId))
        if (comments.isEmpty()) state.empty(context.getString(R.string.chat_no_comments)) else state.content()
        val can = chat?.let { it.canPost || it.canComment } ?: true
        composer.visible = can
        disabled.visible = !can
    }

    private fun send() {
        val body = composer.field.markdown().trim()
        if (body.isEmpty() || composer.sending) return
        composer.sending = true
        scope.launch {
            try {
                for (part in splitMessage(body)) comments = (comments + vm.api.sendMessage(chatId, part, null, postId)).distinctBy { it.id }
                composer.field.clearText()
                render()
                list.post { if (adapter.itemCount > 0) list.scrollToPosition(adapter.itemCount - 1) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                screen.app.toast(apiErrorText(context, e))
            } finally {
                composer.sending = false
            }
        }
    }

    fun closePanel(): Boolean = composer.closePanel()

    override fun onLong(m: MessageResponse, row: MessageRow) = commentMenu(screen, m, null) { updated -> comments = comments.map { if (it.id == updated.id) updated else it }; render() }
    override fun onUser(userId: String) = screen.open(Dest.UserProfile(userId))
    override fun onImage(m: MessageResponse, att: AttachmentResponse) = MediaViewer.show(screen, m.attachments.filter { it.isImage && !it.isSticker }, m.attachments.filter { it.isImage && !it.isSticker }.indexOfFirst { it.id == att.id }.coerceAtLeast(0), null)

    private companion object {
        val REFRESH = setOf(ChatEventPayload.MESSAGE_CREATED, ChatEventPayload.MESSAGE_UPDATED, ChatEventPayload.MESSAGE_DELETED)
    }
}

/** Меню комментария: ответить (лента канала), копировать, правка и удаление своих. */
private fun commentMenu(screen: AppScreen, m: MessageResponse, onReply: (() -> Unit)?, onChanged: (MessageResponse) -> Unit) {
    if (m.deleted) return
    val vm = screen.vm
    val c = screen.context
    fun api(block: suspend () -> MessageResponse) {
        screen.launch { try { onChanged(block()) } catch (e: CancellationException) { throw e } catch (e: Exception) { screen.app.toast(apiErrorText(c, e)) } }
    }
    val items = buildList {
        if (onReply != null) add(MenuItem(c.getString(R.string.chat_reply), R.drawable.ic_reply) { onReply() })
        if (!m.body.isNullOrBlank()) add(MenuItem(c.getString(R.string.chat_copy), R.drawable.ic_copy) {
            (c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("message", TextStyles.strip(m.body)))
            screen.app.toast(c.getString(R.string.chat_copied))
        })
        if (m.senderId == vm.selfUser.value?.id) {
            add(MenuItem(c.getString(R.string.common_edit), R.drawable.ic_edit) { showEditDialog(screen, m) { md -> api { vm.api.editMessage(m.chatId, m.id, md) } } })
            add(MenuItem(c.getString(R.string.common_delete), R.drawable.ic_trash, danger = true) {
                screen.app.overlays.confirm(c, c.getString(R.string.chat_delete_confirm), null, c.getString(R.string.common_delete), danger = true) { api { vm.api.deleteMessage(m.chatId, m.id) } }
            })
        }
    }
    if (items.isNotEmpty()) screen.app.overlays.show(Sheet(c, null, items))
}

/** Комментарии к посту на отдельном экране (телефон). */
class CommentsScreen(override val dest: Dest.Comments) : AppScreen() {
    private lateinit var pane: CommentsPane

    override fun build(): View = page(string(R.string.chat_comments), ime = true) {
        pane = CommentsPane(this@CommentsScreen, dest.chatId, dest.postId, dest.postPreview, null)
        add(pane.view, MATCH, 0) { weight = 1f }
    }

    override fun onBack(): Boolean = pane.closePanel()
    override fun onDestroy() = pane.destroy()
}

/**
 * «Комментарии канала» (#253) — отдельный «чат» для владельца и администраторов: комментарии ко всем
 * постам, подряд идущие под одним постом собраны под его цитатой. Ответ уходит под выбранный пост.
 */
class ChannelCommentsScreen(override val dest: Dest.ChannelComments) : AppScreen(), RowHost {
    private val chatId = dest.chatId
    override val screen: AppScreen get() = this
    override lateinit var player: VoicePlayer
    override var chat: ChatResponse? = null
    override val selfId: String? get() = vm.selfUser.value?.id
    override val secretKey: ByteArray? get() = null
    override val rowWidth: Int get() = list.width - list.paddingLeft - list.paddingRight

    /** Старые сверху, новые снизу. */
    private var comments: List<MessageResponse> = emptyList()
    private val posts = HashMap<String, MessageResponse>()
    private var cursor: String? = null
    private var loaded = false
    private var loadingOlder = false
    private var replyPost: String? = null

    /** Строки: цитата поста (id) либо комментарий. */
    private var rows: List<Any> = emptyList()
    private val lm by lazy { LinearLayoutManager(context).apply { stackFromEnd = true } }
    private var atEnd = true
    private lateinit var list: RecyclerView
    private lateinit var state: StateFrame
    private lateinit var composer: ComposerBar

    override fun build(): View {
        player = VoicePlayer(context, vm, scope)
        return page(string(R.string.redesign_channel_comments), ime = true) { bar ->
            list = RecyclerView(context).apply {
                layoutManager = lm
                itemAnimator = null
                clipToPadding = false
                clipChildren = false
                if (app.isTablet) pad(32.dp, 12.dp) else pad(12.dp)
                addItemDecoration(RowGap(6.dp))
                adapter = Rows()
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { if (loaded && lm.findFirstVisibleItemPosition() in 0..3) loadOlder() }
                })
                addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                    if (r - l != or - ol) post { adapter?.notifyDataSetChanged() }
                    // Клавиатура сжала ленту — нижние комментарии остаются видны.
                    if (b - t != ob - ot && atEnd) post { if (rows.isNotEmpty()) scrollToPosition(rows.lastIndex) }
                }
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { if (dy != 0) atEnd = !rv.canScrollVertically(1) }
                })
            }
            state = add(StateFrame(context, list), MATCH, 0) { weight = 1f; bg { it.chatBg } }
            composer = ComposerBar(this@ChannelCommentsScreen, string(R.string.redesign_comment_hint)) { send() }
            composer.bg { it.chatBg }
            add(composer, MATCH, WRAP)
            state.loading()
            launch {
                chat = runCatching { vm.repo.refreshChat(chatId) }.getOrNull() ?: vm.repo.cachedChatInfo(chatId)
                bar.setSubtitle(string(R.string.redesign_channel_comments_sub, chat?.title ?: ""))
                load()
            }
            launch {
                SseHub.events.collect { e ->
                    val id = when (e) { is SseHub.SseEvent.Notification -> e.payload.chatId; is SseHub.SseEvent.Chat -> if (e.payload.type == ChatEventPayload.CHAT_TYPING || e.payload.type == ChatEventPayload.CHAT_READ) null else e.payload.chatId; else -> null }
                    if (id == chatId) { delay(300); load() }
                }
            }
            renderComposer()
        }
    }

    override fun onBack(): Boolean = composer.closePanel()
    override fun onDestroy() = player.stop()

    private suspend fun load() {
        try {
            val page = vm.api.channelComments(chatId)
            val fresh = page.items.reversed()
            page.posts.forEach { posts[it.id] = it }
            if (!loaded) cursor = page.nextCursor
            // Подгруженную историю сохраняем; удалённые и правленые в первой странице обновятся.
            val oldest = fresh.firstOrNull()?.createdAt
            comments = if (oldest == null) fresh else comments.filter { it.createdAt < oldest } + fresh
            loaded = true
            render()
            if (atEnd && rows.isNotEmpty()) list.scrollToPosition(rows.lastIndex)
            if (isShown && page.unreadCount > 0) runCatching { vm.api.markChannelCommentsRead(chatId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!loaded) state.error(apiErrorText(context, e)) { state.loading(); launch { load() } }
        }
    }

    private fun loadOlder() {
        val c = cursor ?: return
        if (loadingOlder) return
        loadingOlder = true
        launch {
            try {
                val page = vm.api.channelComments(chatId, c)
                page.posts.forEach { posts[it.id] = it }
                comments = (page.items.reversed() + comments).distinctBy { it.id }
                cursor = page.nextCursor
                val first = lm.findFirstVisibleItemPosition()
                val anchor = rows.drop(first.coerceAtLeast(0)).firstOrNull { it is MessageResponse } as? MessageResponse
                val top = anchor?.let { lm.findViewByPosition(rows.indexOf(it))?.top }
                render()
                // Лента перестроена целиком — вернуть то же сообщение на то же место.
                if (anchor != null && top != null) lm.scrollToPositionWithOffset(rows.indexOfFirst { (it as? MessageResponse)?.id == anchor.id }, top - list.paddingTop)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.toast(apiErrorText(context, e))
            } finally {
                loadingOlder = false
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun render() {
        rows = buildList {
            var post: String? = null
            for (m in comments) {
                val id = m.parentMessageId ?: continue
                if (id != post) { post = id; add(id) }
                add(m)
            }
        }
        list.adapter?.notifyDataSetChanged()
        if (rows.isEmpty()) state.empty(string(R.string.redesign_no_channel_comments)) else state.content()
        // По умолчанию отвечаем под постом последнего комментария.
        if (replyPost == null) replyPost = comments.lastOrNull()?.parentMessageId
        renderComposer()
    }

    private fun renderComposer() {
        val post = replyPost
        composer.visible = post != null
        if (post != null) composer.field.hint = string(R.string.redesign_reply_under, posts[post]?.let { postText(context, it) }?.take(22) ?: "")
    }

    private fun replyTo(m: MessageResponse) {
        replyPost = m.parentMessageId
        renderComposer()
        // «@ник» — чтобы автор получил упоминание (#27).
        if (m.senderId != selfId && composer.field.plain.isBlank()) chat?.participants?.firstOrNull { it.userId == m.senderId }?.let { composer.field.setPlain("@${it.username} ") }
        showKeyboard(composer.field)
    }

    private fun send() {
        val post = replyPost ?: return
        val body = composer.field.markdown().trim()
        if (body.isEmpty() || composer.sending) return
        composer.sending = true
        launch {
            try {
                for (part in splitMessage(body, MAX_MESSAGE_LENGTH)) comments = (comments + vm.api.sendMessage(chatId, part, null, post)).distinctBy { it.id }
                composer.field.clearText()
                render()
                list.scrollToPosition(rows.lastIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.toast(apiErrorText(context, e))
            } finally {
                composer.sending = false
            }
        }
    }

    override fun canReply(m: MessageResponse) = !m.deleted
    override fun onSwipeReply(m: MessageResponse) = replyTo(m)
    override fun onTap(m: MessageResponse) = replyTo(m)
    override fun onUser(userId: String) = open(Dest.UserProfile(userId))
    override fun onImage(m: MessageResponse, att: AttachmentResponse) = MediaViewer.show(this, listOf(att), 0, null)
    override fun onLong(m: MessageResponse, row: MessageRow) {
        hideKeyboard(composer.field)
        commentMenu(this, m, { replyTo(m) }) { u -> comments = comments.map { if (it.id == u.id) u else it }; render() }
    }

    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == 0) {
                val q = PostQuote(context, string(R.string.redesign_post_open))
                q.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { topMargin = 10.dp }
                val h = object : RecyclerView.ViewHolder(q) {}
                q.setOnClickListener { (rows.getOrNull(h.bindingAdapterPosition) as? String)?.let { open(Dest.Chat(chatId, it)) } }
                return h
            }
            val col = context.vbox { clipChildren = false; layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
            val h = object : RecyclerView.ViewHolder(col) {}
            col.addView(MessageRow(context, this@ChannelCommentsScreen), LinearLayout.LayoutParams(MATCH, WRAP))
            col.text(string(R.string.chat_reply), Type.CaptionBold) {
                pad(8.dp, 6.dp, 24.dp, 8.dp)
                color { it.link }
                setOnClickListener { (rows.getOrNull(h.bindingAdapterPosition) as? MessageResponse)?.let { replyTo(it) } }
            }
            return h
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val it = rows[position]) {
                is String -> (holder.itemView as PostQuote).bind(posts[it]?.let { p -> postText(context, p) } ?: string(R.string.reply_kind_message))
                is MessageResponse -> (holder.itemView as LinearLayout).let { col ->
                    (col.getChildAt(0) as MessageRow).bind(it, RowState())
                    col.getChildAt(1).visible = !it.deleted && it.senderId != selfId
                }
            }
        }
    }
}
