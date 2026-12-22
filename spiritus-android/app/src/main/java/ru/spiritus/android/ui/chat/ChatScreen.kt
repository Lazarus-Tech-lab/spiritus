package ru.spiritus.android.ui.chat

import android.Manifest
import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.ChatScrollStore
import ru.spiritus.android.core.KeyboardStickers
import ru.spiritus.android.core.MAX_MESSAGE_LENGTH
import ru.spiritus.android.core.MessageQuote
import ru.spiritus.android.core.ScrollAnchor
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.core.splitMessage
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.KeyboardStickerImporter
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.core.cache.PendingAttachment
import ru.spiritus.android.data.SendOutcome
import ru.spiritus.android.data.SendSpec
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.MediaCompress
import ru.spiritus.android.ui.PendingShare
import ru.spiritus.android.ui.SidePanelOwner
import ru.spiritus.android.ui.TypingStrings
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.requiresSecureFlag
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.divider
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.imeHeight
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.screens.presenceLabel
import ru.spiritus.android.ui.typingLabel
import ru.spiritus.android.ui.typingNames
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.SAVED_AVATAR_COLOR
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.requestPermissions
import ru.spiritus.android.ui.widgets.titleFor

/**
 * Экран чата (#253): сборка шапки, закрепа, ленты и поля ввода. Данные — [Timeline], строки —
 * [MessageRow], запись — [VoiceRecorderState]/[VideoNoteRecorderState], ввод — [ComposerBar],
 * меню сообщения — [MessageMenu]. На планшете вложения, стикеры и комментарии живут в правой панели.
 */
class ChatScreen(override val dest: Dest.Chat) : AppScreen(), RowHost, SidePanelOwner, RecordButton.Events {
    private val chatId = dest.chatId
    private lateinit var timeline: Timeline
    override lateinit var player: VoicePlayer
    private lateinit var voice: VoiceRecorderState
    private lateinit var video: VideoNoteRecorderState

    private lateinit var root: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var avatar: AvatarView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCount: TextView
    private lateinit var selectionForward: View
    private lateinit var selectionDelete: View
    private lateinit var pinned: LinearLayout
    private lateinit var pinnedText: TextView
    private lateinit var state: StateFrame
    private lateinit var list: RecyclerView
    private lateinit var down: ImageView
    private lateinit var replyBar: LinearLayout
    private lateinit var replyTitle: TextView
    private lateinit var replyText: TextView
    private lateinit var counter: TextView
    private lateinit var readonly: TextView
    private lateinit var composer: ComposerBar
    private lateinit var mentions: MentionSuggestions
    private lateinit var suggestions: StickerSuggestions
    private lateinit var recordButton: RecordButton
    private lateinit var voicePanel: VoicePanel
    private lateinit var videoOverlay: VideoNoteOverlay
    private lateinit var adapter: TimelineAdapter
    private val lm by lazy { LinearLayoutManager(context).apply { stackFromEnd = true } }

    private var outbox: List<OutboxEntry> = emptyList()
    private var replyTo: MessageResponse? = null
    private var selected: Set<String> = emptySet()
    private var textSelectId: String? = null
    private var highlighted: String? = null
    private var lastKey: String? = null
    private var positioned = false
    private var atEnd = true
    private var jumpJob: Job? = null
    private var saveJob: Job? = null
    private var keyboardOpen = false
    private var lastTypingSent = 0L
    private var holdMode = "voice"
    private var unknownTyping: Set<String> = emptySet()
    /** Что открыто справа на планшете: attachments, stickers, comments. */
    private var panel: String? = null

    // ---------- RowHost ----------

    override val screen: AppScreen get() = this
    override val chat: ChatResponse? get() = timeline.chat
    override val selfId: String? get() = vm.selfUser.value?.id
    override val secretKey: ByteArray? get() = if (timeline.isSecret) timeline.secretKey else null
    override val rowWidth: Int get() = list.width - list.paddingLeft - list.paddingRight
    override val selecting: Boolean get() = selected.isNotEmpty()
    private val type: String? get() = timeline.chat?.type
    private val canPost: Boolean get() = timeline.chat?.canPost ?: true

    // ---------- Построение ----------

    override fun build(): View {
        timeline = Timeline(vm, chatId, context, scope)
        player = VoicePlayer(context, vm, scope).apply { onFinished = { playNext(it) } }
        voice = VoiceRecorderState(context, scope, app::toast)
        video = VideoNoteRecorderState(context, scope, app::toast)
        voice.onSend = { f, sec, levels -> sendRecording(f, "audio/mp4", "VOICE", sec.coerceAtLeast(1), WaveformCodec.encode(levels)) }
        video.onSend = { f, sec -> sendRecording(f, "video/mp4", "VIDEO_MESSAGE", sec.coerceIn(1, MAX_VIDEO_NOTE_SEC), null) }

        root = FrameLayout(context)
        root.addView(context.vbox {
            bg { it.bg }
            insetsPadding(top = true, bottom = true, ime = true)
            buildTopBar()
            buildSelectionBar()
            buildPinned()
            buildTimeline()
            buildBottom()
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        videoOverlay = VideoNoteOverlay(context, video, scope)
        videoOverlay.visible = false
        // Пока палец на кнопке записи, касания идут ей; оверлей рисуется поверх всего чата.
        root.addView(videoOverlay, FrameLayout.LayoutParams(MATCH, MATCH))

        watch(timeline) { render() }
        watch(voice) { renderVoice() }
        watch(video) { videoOverlay.render() }
        vm.repo.outboxVersion.watch { outbox = vm.repo.outboxForChat(chatId); render() }
        vm.selfUser.watch { render() }
        vm.recordMode.watch { recordButton.video = it == "video" }
        timeline.start()
        dest.highlightId?.let { jumpTo(it) }
        launch { takeShare() }
        return root
    }

    private fun LinearLayout.buildTopBar() {
        topBar = hbox(MATCH, if (app.isTablet) 56.dp else 60.dp) {
            pad(4.dp, 0)
            if (!app.isTablet) iconButton(R.drawable.ic_back, string(R.string.common_back), { it.text }) { close() }
            hbox(0, MATCH) {
                weight = 1f
                gravity = Gravity.CENTER_VERTICAL
                pad(if (app.isTablet) 16.dp else 0, 0, 8.dp, 0)
                avatar = add(AvatarView(context, 40.dp), 40.dp, 40.dp)
                vbox(0, WRAP) {
                    weight = 1f
                    margins(start = 12.dp)
                    title = text("", Type.Toolbar) { singleLine() }
                    subtitle = text("", Type.Subtitle) { singleLine(); margins(top = 2.dp) }
                }
                clickable(12f.dp) { openInfo() }
            }
            iconButton(R.drawable.ic_search, string(R.string.redesign_search_in_chat), { it.text }) { open(Dest.SearchInChat(chatId)) }
            if (app.isTablet) iconButton(R.drawable.ic_panel, string(R.string.redesign_attachments), { it.text }) { togglePanel("attachments") }
            iconButton(R.drawable.ic_more, string(R.string.chat_menu), { it.text }) { showChatMenu() }
        }
    }

    private fun LinearLayout.buildSelectionBar() {
        selectionBar = hbox(MATCH, if (app.isTablet) 56.dp else 60.dp) {
            pad(4.dp, 0)
            iconButton(R.drawable.ic_close, string(R.string.common_cancel), { it.text }) { clearSelection() }
            selectionCount = text("", Type.Toolbar, 0) { weight = 1f; margins(start = 8.dp) }
            selectionForward = iconButton(R.drawable.ic_forward, string(R.string.chat_forward), { it.text }) { forwardSelected() }
            selectionDelete = iconButton(R.drawable.ic_trash, string(R.string.common_delete), { it.danger }) { deleteSelected() }
            visible = false
        }
        divider()
    }

    private fun LinearLayout.buildPinned() {
        pinned = hbox(MATCH, 52.dp) {
            pad(if (app.isTablet) 20.dp else 16.dp, 0, 4.dp, 0)
            add(View(context), 3.dp, 34.dp) { themed { p -> background = roundRect(p.brand, 2f.dp) } }
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 12.dp)
                text(string(R.string.chat_pinned_message), Type.Section) { color { it.link } }
                pinnedText = text("", Type.Preview) { singleLine(); margins(top = 2.dp) }
            }
            iconButton(R.drawable.ic_unpin, string(R.string.chat_unpin_message)) { unpin() }
            clickable { timeline.chat?.pinnedMessage?.let { jumpTo(it.id) } }
            visible = false
        }
    }

    private fun LinearLayout.buildTimeline() {
        list = RecyclerView(context).apply {
            layoutManager = lm
            itemAnimator = null
            clipToPadding = false
            clipChildren = false
            if (app.isTablet) pad(32.dp, 12.dp) else pad(12.dp)
            addItemDecoration(RowGap(if (app.isTablet) 8.dp else 6.dp))
        }
        adapter = TimelineAdapter(this@ChatScreen, vm.repo.uploadProgress, onRetry = { row -> launch { applyOutcome(vm.repo.retryEntry(row.id), clearReply = false) } }, onDrop = { row -> launch { vm.repo.deleteEntry(row.id) } })
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                // dy == 0 — перекладка (например, сжатие ленты), а не прокрутка: признак «у низа» она не меняет.
                if (dy != 0) atEnd = !rv.canScrollVertically(1)
                onListScrolled()
            }
        })
        // Предел ширины пузыря зависит от ширины ленты (правая панель, сжатие списка чатов, поворот).
        list.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol) MAIN.post { if (!isDestroyed) { render(); if (atEnd && positioned) scrollToEnd() } }
            if (b - t != ob - ot) MAIN.post { onListResized() }
        }
        state = StateFrame(context, list)
        frame(MATCH, 0) {
            weight = 1f
            bg { it.chatBg }
            addView(state, FrameLayout.LayoutParams(MATCH, MATCH))
            down = ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_down)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = string(R.string.chat_scroll_down)
                themed { p -> background = roundRect(p.bg, 22f.dp, p.line, 1.dp); imageTintList = android.content.res.ColorStateList.valueOf(p.muted) }
                setOnClickListener { scrollToEnd(smooth = true) }
                visible = false
            }
            addView(down, FrameLayout.LayoutParams(44.dp, 44.dp, Gravity.BOTTOM or Gravity.END).apply { setMargins(12.dp, 12.dp, 12.dp, 12.dp) })
        }
    }

    private fun LinearLayout.buildBottom() {
        val bottom = vbox(MATCH, WRAP) { bg { it.chatBg }; clipChildren = false; clipToPadding = false }
        clipChildren = false
        replyBar = bottom.hbox(MATCH, 52.dp) {
            bg { it.bg }
            pad(16.dp, 0, 4.dp, 0)
            add(View(context), 3.dp, 34.dp) { themed { p -> background = roundRect(p.brand, 2f.dp) } }
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 12.dp)
                replyTitle = text("", Type.Section) { singleLine(); color { it.link } }
                replyText = text("", Type.Preview) { singleLine(); color { it.muted }; margins(top = 2.dp) }
            }
            iconButton(R.drawable.ic_close, string(R.string.reply_cancel)) { reply(null) }
            visible = false
        }
        counter = bottom.text("", Type.Caption, MATCH) { pad(20.dp, 4.dp); color { it.muted }; visible = false }
        recordButton = RecordButton(context, this@ChatScreen)
        composer = ComposerBar(
            this@ChatScreen, string(R.string.chat_message_hint), recordButton,
            onAttach = { showAttach() },
            onStickers = if (app.isTablet) ({ togglePanel("stickers") }) else null,
            onSticker = { sendSticker(it.id) },
        ) { send() }
        val field = composer.field
        mentions = MentionSuggestions(this@ChatScreen, field)
        suggestions = StickerSuggestions(this@ChatScreen) { s -> field.clearText(); sendSticker(s.id); launch { vm.settings.pushStickerRecent("${s.packId}:${s.id}") } }
        bottom.add(mentions, MATCH, WRAP)
        bottom.add(suggestions, MATCH, WRAP)
        bottom.add(composer, MATCH, WRAP)
        voicePanel = VoicePanel(context, voice) { app.overlays.confirm(context, string(R.string.record_delete_confirm), null, string(R.string.common_delete), danger = true) { voice.discard() } }
        voicePanel.visible = false
        composer.slot.addView(voicePanel, FrameLayout.LayoutParams(MATCH, 48.dp, Gravity.BOTTOM))
        composer.onEdited = { onTextEdited() }
        field.onSelection = { _, _ -> renderMentions() }
        field.onMedia = { onKeyboardMedia(it) }
        readonly = bottom.text(string(R.string.chat_readonly_channel), Type.Preview, MATCH) { gravity = Gravity.CENTER; pad(16.dp, 16.dp); color { it.muted }; bg { it.surf }; visible = false }
    }

    // ---------- Жизненный цикл ----------

    override fun onShown() = renderPanel()

    override fun onHidden() = saveScroll()

    override val secure: Boolean get() = isBuilt && requiresSecureFlag(type)

    override fun onDestroy() {
        player.stop()
        commentsPane?.destroy()
        voice.release()
        video.release()
    }

    override val swipeBack: Boolean get() = !app.isTablet && voice.state == "idle" && video.state == "idle"

    override fun onBack(): Boolean {
        when {
            video.state != "idle" -> video.discard()
            voice.state == "locked" || voice.state == "preview" -> voice.discard()
            composer.closePanel() -> Unit
            selecting -> clearSelection()
            panel != null -> closeSidePanel()
            else -> return false
        }
        return true
    }

    /** «Поделиться» в чат: медиа — в предпросмотр с подписью, текст — в поле ввода. */
    private fun takeShare() {
        val share = PendingShare.takeFor(chatId) ?: return
        if (share.uris.isNotEmpty()) preview(share.uris, share.text.orEmpty())
        else share.text?.takeIf { it.isNotBlank() }?.let { composer.field.setPlain(it) }
    }

    // ---------- Отрисовка ----------

    private fun render() {
        if (isDestroyed) return
        renderHeader()
        renderBottom()
        app.updateSecure()
        val messages = timeline.display
        when {
            timeline.loading && messages.isEmpty() -> state.loading()
            timeline.errorText != null && messages.isEmpty() -> state.error(timeline.errorText!!) { timeline.retry() }
            messages.isEmpty() && outbox.isEmpty() -> {
                val greet = type != "SELF" && type != "CHANNEL"
                state.empty(string(R.string.chat_empty_title), if (greet) string(R.string.chat_greet_button) else null) { composer.field.setPlain(string(R.string.greet_text)); showKeyboard(composer.field) }
            }
            else -> state.content()
        }
        renderList(messages)
        launchHint()
    }

    private fun renderList(messages: List<MessageResponse>) {
        // У самого низа (с запасом в две строки) новое сообщение прокручивает ленту, при чтении истории — нет.
        val nearBottom = adapter.itemCount == 0 || lm.findLastVisibleItemPosition() >= adapter.itemCount - 3
        val rows = outbox.map { TimelineItem.Outbox(it, timeline.plainBody(it.nonce, it.body)) }
        val items = timelineItems(messages, rows, timeline.loadingOlder) { m ->
            RowState(highlighted = m.id == highlighted, selected = m.id in selected, selectable = m.id == textSelectId)
        }
        val c = timeline.chat
        adapter.submit(items, listOf(rowWidth, selfId, c?.type, c?.role, c?.allowComments, c?.participants, secretKey?.let { System.identityHashCode(it) }, selecting))
        if (messages.isEmpty() && rows.isEmpty()) return
        val key = items.last().key
        if (key == lastKey) return
        val first = lastKey == null
        lastKey = key
        val own = rows.isNotEmpty() || messages.lastOrNull()?.senderId == selfId
        when {
            first -> restorePosition()
            jumpJob?.isActive == true -> Unit
            own || nearBottom -> scrollToEnd()
        }
    }

    private fun restorePosition() {
        // Возвращаем место, на котором вышли из чата (#152); у низа место не хранится.
        val a = ChatScrollStore.load(context, chatId)
        val i = a?.let { adapter.indexOf(it.messageId) } ?: -1
        if (dest.highlightId == null) { if (i >= 0) { atEnd = false; lm.scrollToPositionWithOffset(i, -a!!.offset) } else scrollToEnd() }
        positioned = true
    }

    private fun renderHeader() {
        val c = timeline.chat ?: return
        val other = c.otherParticipant(selfId)
        val personal = c.type == "DIRECT" || c.type == "SECRET"
        title.text = c.titleFor(context, selfId)
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, if (c.type == "SECRET") context.getDrawable(R.drawable.ic_lock)?.mutate()?.apply { setTint(Theme.palette.muted); setBounds(0, 0, 16.dp, 16.dp) } else null, null)
        if (c.type == "SELF") avatar.setIcon(R.drawable.ic_bookmark, SAVED_AVATAR_COLOR)
        else {
            val url = if (personal) other?.avatarUrl else c.avatarUrl
            avatar.set(title.text.toString(), if (personal) other?.userId ?: c.id else c.id, Images.versioned(url?.let { vm.api.absoluteUrl(it) }, if (personal) other?.updatedAt else c.updatedAt), scope)
        }
        val ids = timeline.typingUntil.keys
        val unknown = ids.filterTo(HashSet()) { id -> c.participants.none { it.userId == id } }
        // Печатает участник, которого ещё нет в списке, — перечитать состав один раз.
        if (unknown.isNotEmpty() && unknown != unknownTyping) { unknownTyping = unknown; launch { timeline.refreshChatInfo() } }
        val typing = typingLabel(typingNames(ids, c.participants), personal, typingStrings)
        val status = when (c.type) {
            "DIRECT", "SECRET" -> other?.let { presenceLabel(context, it.online, it.lastSeenAt) }
            "GROUP" -> string(R.string.chat_group_members, c.participants.size)
            "CHANNEL" -> string(R.string.chat_channel_subscribers)
            else -> null
        }
        subtitle.text = typing ?: status
        subtitle.visible = !subtitle.text.isNullOrBlank()
        subtitle.setTextColor(if (typing != null || (personal && other?.online == true)) Theme.palette.link else Theme.palette.muted)
        val p = c.pinnedMessage
        pinned.visible = p != null
        if (p != null) pinnedText.text = replySnippet(context, timeline.plain(p).toReplyPreview(null))
        topBar.visible = !selecting
        selectionBar.visible = selecting
        if (selecting) {
            selectionCount.text = string(R.string.chat_selected_count, selected.size)
            selectionForward.visible = c.type != "SECRET"
            selectionDelete.visible = ownSelected().isNotEmpty()
        }
    }

    private val typingStrings by lazy {
        val res = context.resources
        TypingStrings(
            plain = res.getString(R.string.chat_typing),
            named = { res.getString(R.string.chat_typing_named, it) },
            pair = { a, b -> res.getString(R.string.chat_typing_two, a, b) },
            more = { name, n -> res.getQuantityString(R.plurals.chat_typing_and_more, n, name, n) },
            someone = res.getString(R.string.chat_typing_someone),
        )
    }

    private fun renderBottom() {
        composer.visible = canPost && !selecting
        readonly.visible = !canPost
        replyBar.visible = replyTo != null && canPost && !selecting
        composer.field.hint = string(if (type == "CHANNEL") R.string.redesign_new_post else if (type == "SECRET") R.string.secret_placeholder else R.string.chat_message_hint)
        renderMentions()
    }

    private fun renderMentions() = mentions.update(if (type == "GROUP" || type == "CHANNEL") timeline.chat?.participants else null, selfId)

    private fun onTextEdited() {
        val text = composer.field.plain
        renderMentions()
        if (!timeline.isSecret) suggestions.update(text)
        val length = composer.field.markdown().length
        counter.visible = length > MAX_MESSAGE_LENGTH * 9 / 10
        if (counter.visible) counter.text = string(R.string.compose_length_counter, length, MAX_MESSAGE_LENGTH)
        // Своё «печатает…» — не чаще раза в 4 с; в «Избранном» некому показывать.
        val now = System.currentTimeMillis()
        if (text.isNotBlank() && timeline.chat != null && type != "SELF" && now - lastTypingSent >= 4_000) {
            lastTypingSent = now
            launch { runCatching { vm.api.sendTyping(chatId) } }
        }
    }

    /** Первая встреча с кнопкой записи: объясняем тап и удержание. */
    private fun launchHint() {
        if (!canPost || timeline.chat == null) return
        val prefs = context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("record_hint_shown", false)) return
        prefs.edit().putBoolean("record_hint_shown", true).apply()
        app.toast(string(R.string.record_first_hint))
    }

    // ---------- Прокрутка ----------

    private fun scrollToEnd(smooth: Boolean = false) {
        val last = adapter.itemCount - 1
        if (last < 0) return
        atEnd = true
        // Издалека плавная прокрутка идёт через всю историю — сначала перескочить ближе.
        if (smooth && last - lm.findLastVisibleItemPosition() < 30) list.smoothScrollToPosition(last) else lm.scrollToPositionWithOffset(last, 0).also { list.post { list.scrollBy(0, Int.MAX_VALUE / 4) } }
    }

    private fun onListScrolled() {
        down.visible = list.canScrollVertically(1)
        if (positioned && lm.findFirstVisibleItemPosition() in 0..3 && timeline.messages.isNotEmpty()) timeline.loadOlder { app.toast(it) }
        saveJob?.cancel()
        saveJob = launch { delay(400); saveScroll() }
    }

    private fun saveScroll() {
        if (!positioned || adapter.itemCount == 0) return
        val i = (lm.findFirstVisibleItemPosition()..lm.findLastVisibleItemPosition()).firstOrNull { adapter.items.getOrNull(it) is TimelineItem.Message } ?: return
        val id = (adapter.items[i] as TimelineItem.Message).msg.id
        val top = lm.findViewByPosition(i)?.top ?: return
        ChatScrollStore.save(context, chatId, if (list.canScrollVertically(1)) ScrollAnchor(id, list.paddingTop - top) else null)
    }

    /** У низа лента остаётся внизу при сжатии; настройка «Прокручивать вниз» дополнительно уводит из истории к последнему (#211). */
    private fun onListResized() {
        if (isDestroyed) return
        // Лента стояла внизу — остаётся внизу: при сжатии (клавиатура, поле ввода, закреп) RecyclerView
        // привязывается к последней ещё видимой строке, и нижние сообщения уходят за край.
        if (atEnd && positioned && jumpJob?.isActive != true) scrollToEnd()
        val open = root.imeHeight() > 0
        if (open == keyboardOpen) return
        keyboardOpen = open
        if (open && composer.field.hasFocus() && !selecting) launch { if (vm.settings.scrollOnKeyboard.first()) scrollToEnd() }
    }

    /** К сообщению (цитата, закреп, поиск): догружаем до десяти страниц, затем подсвечиваем. */
    private fun jumpTo(id: String) {
        jumpJob?.cancel()
        jumpJob = launch {
            while (timeline.loading) delay(100)
            var pages = 0
            while (timeline.display.none { it.id == id } && !timeline.reachedStart && pages < 10) {
                val error = timeline.olderPage()
                if (error != null) { app.toast(error); return@launch }
                pages++
            }
            if (timeline.display.none { it.id == id }) return@launch
            highlighted = id
            render()
            positioned = true
            atEnd = false
            lm.scrollToPositionWithOffset(adapter.indexOf(id), list.height / 4)
            delay(3_500)
            highlighted = null
            render()
        }
    }

    // ---------- Действия строк ----------

    override fun onTap(m: MessageResponse) {
        if (selecting) toggleSelection(m)
        else (adapter.indexOf(m.id).takeIf { it >= 0 }?.let { lm.findViewByPosition(it) } as? MessageRow)?.let { showMessageMenu(m, it) }
    }

    override fun onLong(m: MessageResponse, row: MessageRow) {
        when {
            // Повторное долгое нажатие на единственном выбранном — выделение текста (#155).
            selected == setOf(m.id) && !m.body.isNullOrBlank() -> { textSelectId = m.id; render() }
            selecting -> toggleSelection(m)
            else -> showMessageMenu(m, row)
        }
    }

    override fun onDouble(m: MessageResponse) { if (!m.deleted) onReact(m, QUICK_REACTIONS.first()) }
    override fun canReply(m: MessageResponse) = canPost && !m.deleted && !selecting && voice.state == "idle"
    override fun onSwipeReply(m: MessageResponse) = reply(m)
    override fun onReactionUsers(m: MessageResponse) = app.overlays.show(ReactionUsersSheet(this, m))
    override fun onQuote(messageId: String) = jumpTo(messageId)
    override fun onUser(userId: String) = open(Dest.UserProfile(userId))
    override val onHashtag: ((String) -> Unit)? get() = if (type == "SELF" || type == "CHANNEL") ({ tag -> open(Dest.SearchInChat(chatId, tag)) }) else null
    override val onComments: ((MessageResponse) -> Unit)? get() = if (type == "CHANNEL" && (canPost || timeline.chat?.canComment == true)) ({ m -> openComments(m) }) else null

    override fun onImage(m: MessageResponse, att: AttachmentResponse) {
        val images = timeline.display.flatMap { x -> x.attachments.filter { it.isImage && !it.isSticker } }
        MediaViewer.show(this, images, images.indexOfFirst { it.id == att.id }.coerceAtLeast(0), secretKey)
    }

    override fun onSticker(att: AttachmentResponse) {
        val packId = timeline.display.firstOrNull { m -> m.attachments.any { it.id == att.id } }?.stickerPackId ?: return
        app.overlays.show(StickerPackSheet(this, packId, if (canPost && !timeline.isSecret) ({ sendSticker(it.id) }) else null))
    }

    /** Реакция (#9): сразу в ленте, при ошибке — откат. */
    override fun onReact(m: MessageResponse, emoji: String) {
        val before = timeline.messages.firstOrNull { it.id == m.id } ?: return
        val target = before.reactionAfterPick(emoji)
        timeline.replace(before.withMyReaction(target))
        launch {
            try {
                timeline.replace(if (target == null) vm.api.removeReaction(chatId, m.id) else vm.api.setReaction(chatId, m.id, target))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                timeline.replace(before)
                app.toast(apiErrorText(context, e))
                return@launch
            }
            if (target != null) runCatching { vm.settings.pushReactionRecent(target) }
        }
    }

    private fun showMessageMenu(m: MessageResponse, row: MessageRow) {
        if (m.deleted) return
        hideKeyboard(composer.field)
        val own = m.senderId == selfId
        val single = m.attachments.singleOrNull()?.takeIf { !it.isSticker }
        val pinnedNow = timeline.chat?.pinnedMessage?.id == m.id
        val actions = availableMessageActions(m, MessageActionContext(own, type, canPost, pinnedNow, single != null))
        val items = buildList {
            fun item(label: Int, icon: Int, danger: Boolean = false, action: () -> Unit) = add(MenuItem(string(label), icon, danger, action = action))
            for (a in actions) when (a) {
                MessageAction.REPLY -> item(R.string.chat_reply, R.drawable.ic_reply) { reply(m) }
                MessageAction.QUOTE -> item(R.string.chat_quote, R.drawable.ic_quote) { reply(m); composer.field.appendMarkdown(MessageQuote.build(TextStyles.strip(m.body.orEmpty()))) }
                MessageAction.COPY -> item(R.string.chat_copy, R.drawable.ic_copy) { copy(m) }
                MessageAction.EDIT -> item(R.string.common_edit, R.drawable.ic_edit) { edit(m) }
                MessageAction.PIN -> if (pinnedNow) item(R.string.chat_unpin_message, R.drawable.ic_unpin) { unpin() } else item(R.string.chat_pin_message, R.drawable.ic_pin) { pin(m) }
                MessageAction.RECEIPTS -> item(R.string.read_receipts_title, R.drawable.ic_done_all) { app.overlays.show(ReceiptsSheet(this@ChatScreen, m)) }
                MessageAction.REACTIONS -> item(R.string.reactions_sheet_title, R.drawable.ic_emoji) { onReactionUsers(m) }
                MessageAction.SAVE_MEDIA -> if (m.attachments.any { !it.isSticker }) item(R.string.common_save, R.drawable.ic_save) { saveMedia(m) }
                MessageAction.OPEN_MEDIA -> if (single != null && !single.isAudio) item(R.string.chat_open_file, R.drawable.ic_file) { if (single.isImage) onImage(m, single) else downloadAndOpen(context, vm, single, secretKey) }
            }
            if (m.nonce == null && type != "SECRET") item(R.string.chat_forward, R.drawable.ic_forward) { open(Dest.ForwardPicker(chatId, listOf(m.id))) }
            item(R.string.redesign_select, R.drawable.ic_check) { toggleSelection(m) }
            if (own) item(R.string.common_delete, R.drawable.ic_trash, danger = true) { delete(m) }
        }
        launch {
            val quick = sortedQuickReactions(vm.settings.reactionRecents.first())
            app.overlays.show(MessageMenu(this@ChatScreen, row, own && type != "CHANNEL", quick, m.reactions.firstOrNull { it.mine }?.emoji, items) { onReact(m, it) })
        }
    }

    private fun copy(m: MessageResponse) {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("message", TextStyles.strip(m.body.orEmpty())))
        app.toast(string(R.string.chat_copied))
    }

    private fun saveMedia(m: MessageResponse) = m.attachments.filter { !it.isSticker }.forEach { downloadAndSave(context, vm, it, secretKey, app::toast) }

    private fun edit(m: MessageResponse) = showEditDialog(this, m) { md -> api { timeline.replace(vm.api.editMessage(chatId, m.id, md)) } }

    private fun delete(m: MessageResponse) = app.overlays.confirm(context, string(R.string.chat_delete_confirm), null, string(R.string.common_delete), danger = true) {
        api { timeline.replace(vm.api.deleteMessage(chatId, m.id)) }
    }

    private fun pin(m: MessageResponse) = api { vm.api.pinMessage(chatId, m.id); timeline.refreshChatInfo() }
    private fun unpin() = api { vm.api.unpinMessage(chatId); timeline.refreshChatInfo() }

    /** Вызов сервера с показом ошибки. */
    private fun api(block: suspend () -> Unit) {
        launch { try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { app.toast(apiErrorText(context, e)) } }
    }

    private fun reply(m: MessageResponse?) {
        replyTo = m
        if (m != null) {
            val name = if (m.senderId == selfId) string(R.string.reply_you) else timeline.chat?.participants?.firstOrNull { it.userId == m.senderId }?.displayName ?: "?"
            replyTitle.text = string(R.string.reply_to_name, name)
            replyText.text = replySnippet(context, m.toReplyPreview(name))
            showKeyboard(composer.field)
        }
        renderBottom()
    }

    // ---------- Мультивыбор ----------

    private fun toggleSelection(m: MessageResponse) {
        selected = selected.toggle(m.id)
        if (selected != setOf(textSelectId)) textSelectId = null
        if (selecting) hideKeyboard(composer.field)
        render()
    }

    private fun clearSelection() { selected = emptySet(); textSelectId = null; render() }
    private fun selectedMessages() = timeline.display.filter { it.id in selected }
    private fun ownSelected() = selectedMessages().filter { it.senderId == selfId && !it.deleted }

    private fun forwardSelected() {
        val ids = selectedMessages().filter { !it.deleted && it.nonce == null }.map { it.id }
        if (ids.isEmpty()) { app.toast(string(R.string.chat_forward_unavailable)); return }
        clearSelection()
        open(Dest.ForwardPicker(chatId, ids))
    }

    private fun deleteSelected() {
        val targets = ownSelected()
        val skipped = selected.size - targets.size
        app.overlays.confirm(context, string(R.string.chat_delete_selected_confirm, targets.size), null, string(R.string.common_delete), danger = true) {
            clearSelection()
            api {
                for (m in targets) timeline.replace(vm.api.deleteMessage(chatId, m.id))
                if (skipped > 0) app.toast(string(R.string.chat_delete_own_only))
            }
        }
    }

    // ---------- Меню чата ----------

    private fun openInfo() {
        when (type) {
            "DIRECT", "SECRET" -> timeline.chat?.otherParticipant(selfId)?.let { open(Dest.UserProfile(it.userId)) }
            "GROUP", "CHANNEL" -> open(Dest.ChatInfo(chatId))
        }
    }

    private fun showChatMenu() {
        val c = timeline.chat ?: return
        hideKeyboard(composer.field)
        val personal = c.type == "DIRECT" || c.type == "SECRET"
        val items = buildList {
            if (c.type != "SELF") add(MenuItem(string(if (personal) R.string.chat_menu_profile else R.string.chat_info), if (personal) R.drawable.ic_person else R.drawable.ic_info) { openInfo() })
            if (!app.isTablet) add(MenuItem(string(R.string.redesign_attachments), R.drawable.ic_image) { open(Dest.Attachments(chatId)) })
            if (c.type == "CHANNEL" && (c.role == "OWNER" || c.role == "ADMIN")) add(MenuItem(string(R.string.redesign_channel_comments), R.drawable.ic_comment) { open(Dest.ChannelComments(chatId)) })
            add(MenuItem(string(if (c.isPinned) R.string.chat_unpin else R.string.chat_pin), if (c.isPinned) R.drawable.ic_unpin else R.drawable.ic_pin) {
                api { timeline.chat = if (c.isPinned) vm.api.unpinChat(chatId) else vm.api.pinChat(chatId) }
            })
            add(MenuItem(string(R.string.chat_notifications), if (c.isMuted()) R.drawable.ic_bell_off else R.drawable.ic_bell) {
                app.overlays.show(ChatNotificationsSheet(this@ChatScreen, c) { muted, until, preview, sound, vibrate ->
                    api { timeline.chat = vm.api.updateNotificationSettings(chatId, muted, until, preview, sound, vibrate) }
                })
            })
            add(MenuItem(string(R.string.chat_clear_history), R.drawable.ic_clear_history) {
                app.overlays.confirm(context, string(R.string.chat_clear_history_confirm), null, string(R.string.common_delete), danger = true) {
                    api { vm.api.clearHistory(chatId); timeline.reloadFromScratch() }
                }
            })
            if (c.type == "GROUP" || c.type == "CHANNEL") {
                if (c.role == "OWNER") add(MenuItem(string(R.string.chat_delete_chat), R.drawable.ic_trash, danger = true) {
                    app.overlays.confirm(context, string(R.string.chat_delete_chat), string(R.string.chat_delete_chat_confirm), string(R.string.common_delete), danger = true) { api { vm.api.deleteChat(chatId); close() } }
                }) else {
                    val leave = string(if (c.type == "CHANNEL") R.string.chat_leave_channel else R.string.chat_leave_group)
                    add(MenuItem(leave, R.drawable.ic_logout, danger = true) {
                        app.overlays.confirm(context, leave, string(R.string.chat_leave_confirm), string(R.string.chat_leave_action), danger = true) { api { vm.api.leaveChat(chatId); close() } }
                    })
                }
            }
        }
        app.overlays.show(Sheet(context, null, items))
    }

    // ---------- Правая панель планшета ----------

    private fun openComments(m: MessageResponse) {
        if (!app.isTablet) { open(Dest.Comments(chatId, m.id, m.body)); return }
        val key = "comments:${m.id}"
        if (panel == key) { closeSidePanel(); return }
        panel = key
        sidePanelView = CommentsPane(this, chatId, m.id, m.body) { closeSidePanel() }.also { pane -> commentsPane?.destroy(); commentsPane = pane }.view
        renderPanel()
    }

    private var commentsPane: CommentsPane? = null
    private var sidePanelView: View? = null

    private fun togglePanel(kind: String) {
        if (panel == kind) { closeSidePanel(); return }
        panel = kind
        commentsPane?.destroy()
        commentsPane = null
        sidePanelView = context.vbox {
            bg { it.bg }
            insetsPadding(top = true, bottom = true, start = false)
            sidePanelHeader(string(if (kind == "stickers") R.string.stickers_title else R.string.redesign_attachments)) { closeSidePanel() }
            if (kind == "stickers") add(StickerGrid(this@ChatScreen, 3) { sendSticker(it.id) }, MATCH, 0) { weight = 1f }
            else add(AttachmentsView(this@ChatScreen) { chatId }.also { it.reload() }.view, MATCH, 0) { weight = 1f }
        }
        renderPanel()
    }

    private fun renderPanel() { if (app.isTablet && isShown) app.showSidePanel(sidePanelView) }

    private fun closeSidePanel() { onSidePanelClosed(); renderPanel() }

    override fun onSidePanelClosed() {
        panel = null
        sidePanelView = null
        commentsPane?.destroy()
        commentsPane = null
    }

    // ---------- Отправка ----------

    private fun applyOutcome(o: SendOutcome, clearReply: Boolean = true): Boolean {
        when (o) {
            is SendOutcome.Sent -> launch { timeline.append(listOf(o.message)) }
            SendOutcome.Queued -> app.toast(string(R.string.offline_queued))
            is SendOutcome.Failed -> { app.toast(apiErrorText(context, o.error)); return false }
        }
        if (clearReply) reply(null)
        return true
    }

    /** Через очередь исходящих (#31). Секретный чат без ключа собеседника не отправляет ничего. */
    private suspend fun enqueue(body: String? = null, attachments: List<PendingAttachment> = emptyList(), stickerId: String? = null, compress: Boolean = false, asFiles: Boolean = false): Boolean {
        val key = timeline.secretKey
        if (timeline.isSecret && key == null) { app.toast(string(R.string.secret_wait_peer)); return false }
        return applyOutcome(vm.repo.enqueue(SendSpec(
            chatId = chatId, body = body?.ifEmpty { null }, attachments = attachments, stickerId = stickerId,
            replyToMessageId = replyTo?.id, secretKey = if (timeline.isSecret) key else null, compress = compress, asFiles = asFiles,
        )))
    }

    private fun send() {
        if (voice.state == "locked") { voice.finishSend(); return }
        if (voice.state == "preview") { voice.sendPreview(); return }
        val body = composer.field.markdown().trim()
        if (body.isEmpty() || composer.sending) return
        composer.sending = true
        launch {
            try {
                // Длинный текст (#156) — несколькими сообщениями.
                for (part in splitMessage(body)) if (!enqueue(part)) return@launch
                composer.field.clearText()
            } finally {
                composer.sending = false
            }
        }
    }

    private fun sendSticker(stickerId: String) {
        if (timeline.isSecret) return
        launch { enqueue(stickerId = stickerId) }
    }

    private suspend fun sendRecording(f: File, mime: String, kind: String, sec: Int, waveform: String?): Boolean =
        enqueue(attachments = listOf(PendingAttachment(uri = f.absolutePath, fileName = f.name, contentType = mime, kind = kind, durationSec = sec, waveform = if (timeline.isSecret) null else waveform)))

    private fun showAttach() {
        val open: (List<Uri>) -> Unit = { preview(it, composer.field.markdown()) }
        app.overlays.show(AttachSheet(this, open, open))
    }

    /** Набранный текст становится подписью (#74); поле очищается только после успешной отправки. */
    private fun preview(uris: List<Uri>, caption: String) = app.overlays.show(AttachPreview(this, uris, caption) { media, text, compress, asFiles ->
        launch {
            val parts = splitMessage(text).ifEmpty { listOf("") }
            for ((i, part) in parts.withIndex()) {
                val files = if (i == 0) media.map { PendingAttachment(uri = it.toString(), fileName = "", contentType = "") } else emptyList()
                if (!enqueue(part, files, compress = compress, asFiles = asFiles)) return@launch
            }
            composer.field.clearText()
        }
    })

    /** Медиа с клавиатуры или из буфера: одиночный стикер (#168) — стикером, остальное — в предпросмотр. */
    private fun onKeyboardMedia(uris: List<Uri>) {
        launch {
            val uri = uris.singleOrNull()
            val server = vm.api.server?.id
            val uid = selfId
            if (uri != null && server != null && uid != null && !timeline.isSecret) {
                val bytes = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
                if (bytes != null && KeyboardStickers.looksLikeSticker(bytes)) {
                    val id = runCatching { KeyboardStickerImporter(context, vm.api, server, uid).import(bytes, context.contentResolver.getType(uri) ?: "image/webp", string(R.string.keyboard_sticker_pack)) }
                        .onFailure { AppLog.w("kb-sticker", "import failed", it) }.getOrNull()
                    if (id != null) { sendSticker(id); return@launch }
                }
            }
            // Право на чтение временное — сразу копируем.
            val copied = withContext(Dispatchers.IO) { uris.mapNotNull { MediaCompress.copyToCache(context, it) } }
            if (copied.isEmpty()) app.toast(string(R.string.attach_paste_failed)) else preview(copied, composer.field.markdown())
        }
    }

    // ---------- Запись ----------

    override fun onHold(): Boolean {
        holdMode = vm.recordMode.value
        player.stop()
        val o = app.overlays
        if (holdMode == "video") {
            val camera = Manifest.permission.CAMERA
            if (!AppPermissions.has(context, camera)) {
                context.requestPermissions(o, arrayOf(camera, Manifest.permission.RECORD_AUDIO), R.string.perm_camera_denied, { AppPermissions.has(it, camera) }) {
                    video.cameraGranted = it
                    if (it) app.toast(string(R.string.record_hold_video_hint))
                }
                return false
            }
            video.cameraGranted = true
            composer.closePanel()
            hideKeyboard(composer.field)
            videoOverlay.cancelZone = false
            return video.startHold()
        }
        val mic = arrayOf(Manifest.permission.RECORD_AUDIO)
        if (!AppPermissions.has(context, mic[0])) {
            context.requestPermissions(o, mic, R.string.perm_mic_denied) { if (it) app.toast(string(R.string.record_hold_voice_hint)) }
            return false
        }
        voicePanel.cancelZone = false
        return voice.start()
    }

    override fun onRelease() {
        if (holdMode == "video") {
            if (video.state != "holding") return
            if (video.sec >= 1) video.finishSend() else { app.toast(string(R.string.record_too_short)); video.discard() }
        } else {
            if (voice.state != "holding") return
            if (voice.sec >= 1) voice.finishSend() else { app.toast(string(R.string.record_too_short)); voice.discard() }
        }
    }

    override fun onCancel() { if (holdMode == "video") { if (video.state == "holding") video.discard() } else if (voice.state == "holding") voice.discard() }
    override fun onLock() { if (holdMode == "video") { if (video.state == "holding") video.state = "locked" } else if (voice.state == "holding") voice.state = "locked" }
    override fun onCancelZone(inside: Boolean) { if (holdMode == "video") videoOverlay.cancelZone = inside else voicePanel.cancelZone = inside }

    override fun onSwitchMode() {
        val next = if (vm.recordMode.value == "voice") "video" else "voice"
        vm.setRecordMode(next)
        app.toast(string(if (next == "voice") R.string.record_hold_voice_hint else R.string.record_hold_video_hint))
    }

    private fun renderVoice() {
        val active = voice.state != "idle"
        voicePanel.visible = active
        voicePanel.render()
        if (composer.recording != active) composer.recording = active
        val send = voice.state == "locked" || voice.state == "preview"
        if (composer.forceSend != send) composer.forceSend = send
        root.keepScreenOn = active
    }

    /** Одноразовый переход к следующему голосовому в ленте. */
    private fun playNext(id: String) {
        val order = timeline.display.flatMap { m -> m.attachments.filter { it.isAudio } }
        val i = order.indexOfFirst { it.id == id }
        if (i >= 0 && voice.state == "idle" && video.state == "idle") order.getOrNull(i + 1)?.let { player.play(it, secretKey) }
    }

    private companion object { val MAIN = Handler(Looper.getMainLooper()) }
}

/** Заголовок правой панели планшета: 17/700 и крестик. */
internal fun LinearLayout.sidePanelHeader(title: CharSequence, onClose: () -> Unit) = hbox(MATCH, 56.dp) {
    pad(20.dp, 0, 4.dp, 0)
    text(title, Type.Panel, 0) { weight = 1f; singleLine() }
    iconButton(R.drawable.ic_close, context.getString(R.string.common_close)) { onClose() }
}
