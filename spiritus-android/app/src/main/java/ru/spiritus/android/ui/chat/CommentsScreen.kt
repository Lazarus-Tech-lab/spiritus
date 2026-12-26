package ru.spiritus.android.ui.chat

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.topBar

/**
 * Комментарии к посту канала (перенос `CommentsScreen`, макет §2.5): сверху цитата поста
 * («Пост · открыть в канале»), ниже — комментарии пузырями с авторами, внизу — поле ввода.
 * При открытии и новых комментариях тред отмечается прочитанным (#83).
 */
class CommentsScreen(private val chatId: String, private val postId: String, private val postPreview: String?) : AppScreen() {
    override val dest: Dest get() = Dest.Comments(chatId, postId, postPreview)
    private var chat: ChatResponse? = null
    private var comments: List<MessageResponse> = emptyList()
    private var nextCursor: String? = null
    private var loading = true
    private var errorText: String? = null
    private var sending = false
    private lateinit var list: RecyclerView
    private lateinit var widthTracker: ListWidthTracker
    private lateinit var adapter: ChatAdapter
    private lateinit var placeholder: FrameLayout
    private lateinit var input: RichInput
    private lateinit var inputRow: LinearLayout

    override fun build(): View {
        val env = BubbleEnv(vm, scope, { v -> generateSequence(v) { it.parent as? View }.firstOrNull { it is MessageView }?.let { (it as MessageView).longPress() } }, {}, {})
        env.onOpenVideo = { path -> app.overlays.show(VideoPlayerOverlay(context, scope, path)) }
        adapter = ChatAdapter(env, actions, object : OutboxActions {
            override fun retry(id: String) {}
            override fun delete(id: String) {}
            override fun askCancel(id: String) {}
        }) { _, item ->
            // Комментарии показываем как в группе: с именами авторов.
            MessageBindState(chat?.copy(type = "GROUP"), vm.selfUser.value?.id, item.highlighted, false, false, false,
                widthTracker.width(), false)
        }
        input = RichInput(context)
        return context.vbox {
            themed { p -> setBackgroundColor(p.chatBg) }
            insetsPadding(bottom = true, ime = true)
            topBar(string(R.string.chat_comments), onBack = { close() }, divider = true)
            // Цитата поста (макет §2.5): полоска 3 dp, подложка soft, «Пост · открыть в канале».
            vbox {
                pad(12.dp, 10.dp, 12.dp, 4.dp)
                hbox {
                    gravity = Gravity.TOP
                    themed { p -> background = roundRect(p.soft, 8f.dp) }
                    add(View(context), 3.dp, MATCH) { themed { p -> background = roundRect(p.brand, 2f.dp) } }
                    vbox(0, WRAP) {
                        weight = 1f
                        pad(12.dp, 8.dp, 12.dp, 8.dp)
                        text(string(R.string.redesign_post_open), Type.CaptionBold) { color { it.link } }
                        text(TextStyles.preview(postPreview.orEmpty()).ifBlank { string(R.string.reply_kind_message) }, Type.Preview) {
                            maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; margins(top = 2.dp)
                        }
                    }
                    setOnClickListener { open(Dest.Chat(chatId, postId)) }
                }
            }
            val box = FrameLayout(context)
            addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f))
            list = RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context).apply { stackFromEnd = true }
                adapter = this@CommentsScreen.adapter
                itemAnimator = null
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                        if (!rv.canScrollVertically(1)) loadMore()
                    }
                })
            }
            widthTracker = ListWidthTracker(list).also { it.attach() }
            box.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
            placeholder = FrameLayout(context)
            box.addView(placeholder, FrameLayout.LayoutParams(MATCH, MATCH))
            inputRow = hbox {
                gravity = Gravity.BOTTOM
                pad(8.dp, 8.dp, 8.dp, 8.dp)
                val pill = LinearLayout(context).apply { themed { p -> background = roundRect(p.field, 24f.dp) }; setPadding(16.dp, 0, 8.dp, 0) }
                input.view.hint = string(R.string.chat_add_comment)
                pill.addView(input.view, LinearLayout.LayoutParams(MATCH, WRAP))
                addView(pill, LinearLayout.LayoutParams(0, WRAP, 1f))
                val send = ImageView(context).apply {
                    setImageResource(R.drawable.ic_send); scaleType = ImageView.ScaleType.CENTER
                    contentDescription = string(R.string.common_send)
                    themed { p -> background = oval(p.brand); imageTintList = android.content.res.ColorStateList.valueOf(p.onBrand) }
                    setOnClickListener { send() }
                }
                addView(send, LinearLayout.LayoutParams(48.dp, 48.dp).apply { marginStart = 8.dp })
            }
        }
    }

    private var started = false
    override fun onShown() {
        if (started) return
        started = true
        launch { loadHead() }
        SseHub.events.watch { e ->
            val p = (e as? SseHub.SseEvent.Chat)?.payload
            if ((e is SseHub.SseEvent.Notification && e.payload.chatId == chatId) ||
                (p != null && p.chatId == chatId && p.type in setOf(ChatEventPayload.MESSAGE_CREATED, ChatEventPayload.MESSAGE_UPDATED, ChatEventPayload.MESSAGE_DELETED, ChatEventPayload.MESSAGE_REACTIONS))
            ) loadHead()
        }
    }

    private suspend fun loadHead() {
        try {
            chat = runCatching { vm.api.chat(chatId) }.getOrNull() ?: chat
            val page = vm.api.comments(chatId, postId, null, 50)
            comments = page.items
            nextCursor = page.nextCursor
            errorText = null
        } catch (e: ApiException) {
            // Старые серверы отдают 500 на GET …/comments — собираем комментарии из истории.
            if (e.status in 500..599) runCatching { viaHistory() }.onFailure { errorText = apiErrorText(context, it) }
            else errorText = apiErrorText(context, e)
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
        // #83: тред открыт — комментарии прочитаны.
        runCatching { vm.api.markCommentsRead(chatId, postId) }
        render()
    }

    private suspend fun viaHistory() {
        val collected = ArrayList<MessageResponse>()
        var before: String? = null
        repeat(5) {
            val raw = vm.api.history(chatId, before = before, limit = 100)
            collected += raw.filter { it.parentMessageId == postId }
            if (raw.size < 100) { comments = collected.distinctBy { it.id }.sortedBy { it.createdAt }; nextCursor = null; return }
            before = raw.first().createdAt
        }
        comments = collected.distinctBy { it.id }.sortedBy { it.createdAt }
        nextCursor = null
    }

    private var loadingMore = false
    private fun loadMore() {
        val cursor = nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        launch {
            runCatching { vm.api.comments(chatId, postId, cursor, 50) }
                .onSuccess { comments = (comments + it.items).distinctBy { m -> m.id }; nextCursor = it.nextCursor; render() }
            loadingMore = false
        }
    }

    private fun render() {
        val canComment = chat?.let { it.canPost || it.canComment } ?: true
        inputRow.visible = canComment
        adapter.submitList(comments.map { ChatItem.Msg(it, false, false) }) {
            if (!list.canScrollVertically(1) || comments.size <= 50) list.scrollToPosition((adapter.itemCount - 1).coerceAtLeast(0))
        }
        placeholder.removeAllViews()
        when {
            loading -> placeholder.addView(context.progress(), FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            errorText != null && comments.isEmpty() -> placeholder.addView(context.emptyState(errorText!!, string(R.string.common_retry)) { loading = true; render(); launch { loadHead() } })
            comments.isEmpty() -> placeholder.addView(context.emptyState(string(R.string.chat_no_comments)))
        }
        placeholder.visible = placeholder.childCount > 0
        Theme.apply(placeholder)
    }

    private fun send() {
        val body = input.markdown().trim()
        if (body.isEmpty() || sending) return
        sending = true
        input.clear()
        launch {
            try {
                comments = comments + vm.api.sendMessage(chatId, body, null, postId)
                render()
            } catch (e: Exception) {
                input.setMarkdown(body)
                app.toast(apiErrorText(context, e))
            } finally {
                sending = false
            }
        }
    }

    private val actions = object : MessageActions {
        override fun onTap(m: MessageResponse, anchor: View) = menu(m)
        override fun onLongPress(m: MessageResponse, anchor: View) = menu(m)
        override fun onDoubleTap(m: MessageResponse) {}
        override fun onReplyClick(messageId: String) {}
        override fun onReact(m: MessageResponse, emoji: String) {}
        override fun onReactionUsers(m: MessageResponse, emoji: String) {}
        override fun onComments(m: MessageResponse) {}
        override fun onOpenUser(userId: String) = open(Dest.UserProfile(userId))
        override fun onHashtag(tag: String) {}
        override fun onVoicePlay(attId: String) {}
    }

    private fun menu(m: MessageResponse) {
        val own = m.senderId == vm.selfUser.value?.id
        // #274: владелец/админ канала удаляет чужие комментарии; править — только свои.
        if (m.deleted || !ru.spiritus.android.ui.canDeleteMessage(m, vm.selfUser.value?.id, chat?.type, chat?.role)) return
        app.overlays.show(Sheet(context, null, listOfNotNull(
            if (!own) null else MenuItem(string(R.string.common_edit), R.drawable.ic_edit) {
                app.overlays.prompt(context, string(R.string.common_edit), m.body.orEmpty(), string(R.string.chat_edit_hint), string(R.string.common_save)) { t ->
                    val body = t.trim()
                    if (body.isNotEmpty()) launch {
                        runCatching { vm.api.editMessage(chatId, m.id, body) }
                            .onSuccess { u -> comments = comments.map { if (it.id == u.id) u else it }; render() }
                            .onFailure { app.toast(apiErrorText(context, it)) }
                    }
                    true
                }
            },
            MenuItem(string(R.string.common_delete), R.drawable.ic_trash, danger = true) {
                app.overlays.confirm(context, string(R.string.common_delete), string(R.string.chat_delete_confirm), string(R.string.common_delete), danger = true) {
                    launch {
                        runCatching { vm.api.deleteMessage(chatId, m.id) }
                            .onSuccess { comments = comments.filter { it.id != m.id }; render() }
                            .onFailure { app.toast(apiErrorText(context, it)) }
                    }
                }
            },
        )))
    }

}
