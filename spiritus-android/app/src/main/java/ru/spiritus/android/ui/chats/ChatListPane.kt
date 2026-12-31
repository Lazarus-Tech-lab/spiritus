package ru.spiritus.android.ui.chats

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CommentThreadResponse
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.ChatListTicks
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.chatListTicks
import ru.spiritus.android.ui.folderSwipeOrder
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.Palette
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.layoutGravity
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.spacer
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.tint
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.nextFolderKey
import ru.spiritus.android.ui.typingLabel
import ru.spiritus.android.ui.typingNames
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.setNameBadge
import ru.spiritus.android.ui.widgets.SAVED_AVATAR_COLOR
import kotlin.math.abs

/** Как показывать ленту: телефон, планшет широкая колонка, планшет «до аватарок». */
enum class ChatListMode { PHONE, TABLET, COLLAPSED }

/**
 * Лента чатов по макету #253 (телефон §2.1, планшет §2.9 B): шапка «Чаты» с точкой подключения,
 * луна/солнце слева от поиска, вкладки папок, строки 70/66 dp, «Избранное» серым, FAB «+».
 * Используется и вкладкой «Чаты» телефона, и колонкой списка на планшете.
 */
@SuppressLint("ViewConstructor")
class ChatListPane(
    context: Context,
    private val vm: MainViewModel,
    private val scope: CoroutineScope,
    private val overlays: OverlayHost,
    val state: ChatListState,
    private val callbacks: Callbacks,
) : FrameLayout(context) {

    interface Callbacks {
        fun openChat(chatId: String)
        /** #424: форум-группа открывается списком тем. */
        fun openTopics(chatId: String) = openChat(chatId)
        fun openChannelComments(chatId: String)
        fun newChat()
        fun search()
        fun toggleTheme()
        fun toggleCollapsed() {}
        fun toast(text: CharSequence)
    }

    var mode: ChatListMode = ChatListMode.PHONE
        set(value) { field = value; applyMode() }
    /** Папки вкладками над лентой (телефон всегда; планшет — режим «Как на телефоне»). */
    var showTabs: Boolean = true
        set(value) { field = value; render() }
    /** Выбранный чат (планшет): строка подсвечена [ru.spiritus.android.ui.kit.Palette.soft]. */
    var selectedChatId: String? = null
        set(value) { if (field != value) { field = value; adapter.notifyItemRangeChanged(0, adapter.itemCount, PAYLOAD_SELECTION) } }

    /** Канал, чьи «Комментарии канала» открыты на планшете. */
    var selectedThreadId: String? = null
        set(value) { if (field != value) { field = value; adapter.notifyItemRangeChanged(0, adapter.itemCount, PAYLOAD_SELECTION) } }

    private val header = FrameLayout(context)
    private lateinit var wideHeader: LinearLayout
    private lateinit var narrowHeader: LinearLayout
    private lateinit var connDot: View
    private val themeButtons = ArrayList<ImageView>()
    private val tabsScroll = HorizontalScrollView(context)
    private val tabs = context.hbox { pad(12.dp, 0, 12.dp, 0) }
    private val list = RecyclerView(context)
    private val refresh = SwipeRefreshLayout(context)
    private val placeholder = FrameLayout(context)
    private val fab: ImageView
    private val adapter = Adapter()
    private lateinit var swipe: FolderSwipeFrame
    private var lastRenderedChats: List<Any>? = null
    /** #299: действие после того, как адаптер применил список (сравнение идёт в фоне) — въезд новой папки. */
    private var afterCommit: (() -> Unit)? = null
    private fun runAfterCommit() { afterCommit?.let { afterCommit = null; it() } }
    /** Каналы, под которыми сейчас стоит строка «Комментарии канала» (#45). */
    private var threadChatIds: Set<String> = emptySet()

    init {
        // Отступ под строку состояния (#261): окно рисуется edge-to-edge.
        val column = context.vbox { insetsPadding(top = true) }
        addView(column, LayoutParams(MATCH, MATCH))

        buildHeader()
        column.addView(header, LinearLayout.LayoutParams(MATCH, WRAP))

        tabsScroll.isHorizontalScrollBarEnabled = false
        tabsScroll.addView(tabs)
        val tabsBox = context.vbox {
            addView(tabsScroll, LinearLayout.LayoutParams(MATCH, WRAP))
            add(View(context), MATCH, 1) { themed { p -> setBackgroundColor(p.line) } }
        }
        column.addView(tabsBox, LinearLayout.LayoutParams(MATCH, WRAP))
        // #597: плашка фонового скачивания обновления — вне списка, свайп папок не затрагивает.
        column.addView(ru.spiritus.android.ui.UpdateBanner(context), LinearLayout.LayoutParams(MATCH, WRAP))

        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        list.setPadding(0, 0, 0, 96.dp)
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                if (lm.findLastVisibleItemPosition() >= adapter.itemCount - 3) state.loadMore()
            }
        })
        refresh.addView(list)
        refresh.setOnRefreshListener { state.refresh() }
        refresh.themed { p ->
            setColorSchemeColors(p.accent)
            setProgressBackgroundColorSchemeColor(p.bg)
        }
        val body = FrameLayout(context)
        swipe = FolderSwipeFrame(context).apply { addView(refresh, LayoutParams(MATCH, MATCH)) }
        body.addView(swipe, LayoutParams(MATCH, MATCH))
        body.addView(placeholder, LayoutParams(MATCH, MATCH))
        column.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))

        // FAB «+»: скруглённый квадрат 56 dp, радиус 18, тень (макет §2.1 п.5).
        fab = ImageView(context).apply {
            setImageResource(R.drawable.ic_plus)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.nav_new_chat)
            elevation = 6f.dp
            themed { p ->
                imageTintList = android.content.res.ColorStateList.valueOf(p.onAccent)
                background = rippleBg(roundRect(p.accent, 18f.dp), 18f.dp, withAlpha(p.onAccent, 0.25f))
            }
            setOnClickListener { callbacks.newChat() }
        }
        addView(fab, LayoutParams(56.dp, 56.dp, Gravity.BOTTOM or Gravity.END).apply { setMargins(16.dp, 16.dp, 16.dp, 16.dp) })

        applyMode()
    }

    /** Отступ FAB снизу (над нижней панелью телефона она не нужна — панель снаружи). */
    fun setFabBottom(px: Int) {
        (fab.layoutParams as LayoutParams).bottomMargin = px
        fab.requestLayout()
    }

    private fun buildHeader() {
        wideHeader = context.hbox {
            minimumHeight = 56.dp
            pad(20.dp, 0, 4.dp, 0)
            text(context.getString(R.string.chats_title), Type.Screen) { singleLine() }
            connDot = add(View(context), 9.dp, 9.dp) { margins(start = 8.dp) }
            spacer()
            themeButtons += iconButton(R.drawable.ic_moon, context.getString(R.string.redesign_theme_toggle), { it.text }) { callbacks.toggleTheme() }
            iconButton(R.drawable.ic_search, context.getString(R.string.global_search_title), { it.text }) { callbacks.search() }
            collapseButton = iconButton(R.drawable.ic_collapse, context.getString(R.string.redesign_collapse_list), { it.text }) { callbacks.toggleCollapsed() }
        }
        narrowHeader = context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            pad(0, 4.dp, 0, 4.dp)
            iconButton(R.drawable.ic_expand, context.getString(R.string.redesign_expand_list), { it.text }) { callbacks.toggleCollapsed() }
            themeButtons += iconButton(R.drawable.ic_moon, context.getString(R.string.redesign_theme_toggle), { it.text }) { callbacks.toggleTheme() }
            iconButton(R.drawable.ic_search, context.getString(R.string.global_search_title), { it.text }) { callbacks.search() }
        }
        header.addView(wideHeader, LayoutParams(MATCH, WRAP))
        header.addView(narrowHeader, LayoutParams(MATCH, WRAP))
        // Луна в светлой теме, солнце — в тёмной.
        header.themed { p -> paintConnection(p); themeButtons.forEach { it.setImageResource(if (p.dark) R.drawable.ic_sun else R.drawable.ic_moon) } }
    }

    private var collapseButton: View? = null

    /** Подписаться на состояние; подписки живут, пока жив [scope] владельца. */
    fun bind(scope: CoroutineScope) {
        render()
        val unsubscribe = state.observe { render() }
        scope.launch {
            try { SseHub.connectionState.collect { renderConnection(it) } } finally { unsubscribe() }
        }
    }

    private fun renderConnection(s: SseConnectionState) {
        connection = s
        paintConnection(Theme.palette)
        connDot.contentDescription = context.getString(when (s) {
            SseConnectionState.CONNECTED -> R.string.conn_status_connected
            SseConnectionState.CONNECTING -> R.string.conn_status_connecting
            SseConnectionState.DISCONNECTED -> R.string.conn_status_disconnected
        })
    }

    private var connection: SseConnectionState? = null

    private fun paintConnection(p: Palette) {
        connDot.background = oval(when (connection ?: return) {
            SseConnectionState.CONNECTED -> p.online
            SseConnectionState.CONNECTING -> 0xFFF5A623.toInt()
            SseConnectionState.DISCONNECTED -> p.danger
        })
    }

    private fun applyMode() {
        val collapsed = mode == ChatListMode.COLLAPSED
        wideHeader.visible = !collapsed
        narrowHeader.visible = collapsed
        collapseButton?.visible = mode == ChatListMode.TABLET
        (fab.layoutParams as LayoutParams).apply {
            marginEnd = if (collapsed) 10.dp else 16.dp
            bottomMargin = if (mode == ChatListMode.PHONE) 16.dp else 20.dp
        }
        fab.requestLayout()
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
        render()
    }

    private fun render() {
        val st = state
        val showFolderTabs = showTabs && mode != ChatListMode.COLLAPSED && st.folders.isNotEmpty()
        (tabsScroll.parent as View).visible = showFolderTabs
        if (showFolderTabs) renderTabs()
        refresh.isRefreshing = st.refreshing
        val chats = st.rows
        if (chats !== lastRenderedChats) {
            lastRenderedChats = chats
            // #45: у каналов, под которыми появилась/пропала строка комментариев, — перерисовать линию.
            val ids = chats.mapNotNullTo(HashSet()) { (it as? CommentThreadResponse)?.chatId }
            val treeChanged = ids != threadChatIds
            threadChatIds = ids
            adapter.submitList(chats) {
                if (treeChanged) adapter.notifyItemRangeChanged(0, adapter.itemCount, PAYLOAD_TYPING)
                runAfterCommit()
            }
        } else {
            adapter.notifyItemRangeChanged(0, adapter.itemCount, PAYLOAD_TYPING)
            runAfterCommit()
        }
        placeholder.removeAllViews()
        when {
            st.loading && st.chats.isEmpty() -> placeholder.addView(context.progress(), LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            st.errorText != null && st.chats.isEmpty() ->
                placeholder.addView(context.emptyState(st.errorText!!, context.getString(R.string.common_retry)) { st.retry() })
            chats.isEmpty() && mode != ChatListMode.COLLAPSED ->
                placeholder.addView(context.emptyState(context.getString(if (st.chats.isEmpty()) R.string.redesign_chats_empty else R.string.chat_no_results)))
        }
        placeholder.visible = placeholder.childCount > 0
        Theme.apply(placeholder)
    }

    private fun renderTabs() {
        val st = state
        val keys = listOf<String?>(null) + st.folders.map { it.id } + ChatListState.NO_FOLDER
        val labels = listOf(context.getString(R.string.redesign_folder_all)) + st.folders.map { it.title } + context.getString(R.string.chats_no_folder)
        tabs.removeAllViews()
        keys.forEachIndexed { i, key ->
            val active = st.selectedFolder == key
            tabs.addView(tabView(labels[i], active) {
                val from = keys.indexOf(st.selectedFolder)
                if (key != st.selectedFolder) swipe.switchTo(key, i > from)
            })
        }
        Theme.apply(tabs)
        // Выбранная вкладка — в зоне видимости.
        val sel = keys.indexOf(st.selectedFolder)
        tabs.post { tabs.getChildAt(sel)?.let { v -> tabsScroll.smoothScrollTo((v.left - 24.dp).coerceAtLeast(0), 0) } }
    }

    private fun tabView(label: String, active: Boolean, onClick: () -> Unit): View = context.vbox {
        gravity = Gravity.CENTER_HORIZONTAL
        text(label, Type.Tab) {
            gravity = Gravity.CENTER
            pad(12.dp, 0, 12.dp, 0)
            minHeight = if (mode == ChatListMode.PHONE) 41.dp else 39.dp
            color { if (active) (if (mode == ChatListMode.PHONE) it.accent else it.link) else it.muted }
        }
        add(View(context), MATCH, 3.dp) {
            themed { p -> background = if (active) roundRect(if (mode == ChatListMode.PHONE) p.accent else p.brand, floatArrayOf(3f.dp, 3f.dp, 3f.dp, 3f.dp, 0f, 0f, 0f, 0f)) else null }
        }
        clickable { onClick() }
        layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = 4.dp }
    }

    // ---------- Меню чата (долгое нажатие) ----------

    private fun showMenu(chat: ChatResponse) {
        val st = state
        val items = buildList {
            if (st.folders.isNotEmpty()) add(MenuItem(context.getString(R.string.action_to_folder), R.drawable.ic_folder) { showFolderPicker(chat) })
            add(MenuItem(context.getString(R.string.action_mark_read), R.drawable.ic_done_all) { st.markRead(chat) })
            add(MenuItem(context.getString(if (chat.isPinned) R.string.chat_unpin else R.string.chat_pin), if (chat.isPinned) R.drawable.ic_unpin else R.drawable.ic_pin) {
                st.togglePin(chat) { callbacks.toast(it) }
            })
            add(MenuItem(context.getString(if (chat.isMuted()) R.string.chat_mute_off else R.string.chat_mute_forever), if (chat.isMuted()) R.drawable.ic_bell else R.drawable.ic_bell_off) {
                st.toggleMute(chat)
            })
        }
        overlays.show(Sheet(context, chatTitle(context, chat, vm.selfUser.value?.id), items))
    }

    private fun showFolderPicker(chat: ChatResponse) {
        val st = state
        val items = st.folders.map { f ->
            MenuItem(f.title, R.drawable.ic_folder, checked = chat.chatFolderId == f.id) { st.assignFolder(chat, f.id) }
        } + if (chat.chatFolderId != null) listOf(MenuItem(context.getString(R.string.chat_remove_from_folder), R.drawable.ic_close) { st.assignFolder(chat, null) }) else emptyList()
        overlays.show(Sheet(context, context.getString(R.string.chat_assign_folder), items))
    }

    // ---------- Строки ----------

    private inner class Holder(val row: ChatRow) : RecyclerView.ViewHolder(row)

    private inner class Adapter : ListAdapter<Any, Holder>(DIFF) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(ChatRow(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        })

        override fun onBindViewHolder(holder: Holder, position: Int) = bind(holder.row, getItem(position), full = true)

        override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
            bind(holder.row, getItem(position), full = payloads.isEmpty())
        }
    }

    private fun bind(row: ChatRow, item: Any, full: Boolean) {
        if (item is CommentThreadResponse) bindThread(row, item) else bindRow(row, item as ChatResponse, full)
    }

    /** «Комментарии канала»: аватар-квадрат, «канал · Автор: текст», непрочитанные комментарии. */
    private fun bindThread(row: ChatRow, t: CommentThreadResponse) {
        val p = Theme.palette
        val last = t.lastComment
        row.setMode(mode)
        row.tree = ChatRow.Tree.CHILD
        row.treeColor = ru.spiritus.android.ui.kit.blend(p.line, p.muted, 0.5f)
        row.bindBackground(saved = false, selected = t.chatId == selectedThreadId)
        row.title.text = context.getString(R.string.redesign_channel_comments)
        row.time.text = formatChatListTime(last?.createdAt, localeOf(context))
        val author = if (last?.senderId == vm.selfUser.value?.id) context.getString(R.string.chat_you)
        else state.chats.firstOrNull { it.id == t.chatId }?.participants?.firstOrNull { it.userId == last?.senderId }?.displayName
        val text = when {
            last == null -> context.getString(R.string.redesign_no_channel_comments)
            last.deleted -> context.getString(R.string.chat_deleted_message)
            !last.body.isNullOrBlank() -> TextStyles.preview(last.body)
            else -> mediaPreview(context, last)
        }
        // Название канала — в строке выше, к ней ведёт линия (#45).
        row.preview.text = if (author != null && last != null) "$author: $text" else text
        row.preview.setTextColor(p.muted)
        row.avatar.cornerRadius = 14f.dp
        row.avatar.setIcon(R.drawable.ic_comment, COMMENTS_AVATAR_COLOR)
        row.avatar.setOnline(false)
        listOf(row.channelIcon, row.mutedIcon, row.ticks, row.pinIcon).forEach { it.visible = false }
        val unread = t.unreadCount.toInt()
        row.badge.visible = unread > 0
        row.badge.text = if (unread > 999) "999+" else unread.toString()
        row.badge.background = roundRect(p.accent, 11f.dp)
        row.badge.setTextColor(p.onAccent)
        row.avatar.setBadge(if (mode == ChatListMode.COLLAPSED) unread else 0)
        row.setOnClickListener { callbacks.openChannelComments(t.chatId) }
        row.setOnLongClickListener(null)
        row.contentDescription = "${row.title.text}, ${t.title.orEmpty()}"
    }

    private fun bindRow(row: ChatRow, chat: ChatResponse, full: Boolean) {
        val selfId = vm.selfUser.value?.id
        row.setMode(mode)
        row.tree = if (chat.id in threadChatIds) ChatRow.Tree.PARENT else ChatRow.Tree.NONE
        row.treeColor = ru.spiritus.android.ui.kit.blend(Theme.palette.line, Theme.palette.muted, 0.5f)
        row.bindBackground(chat.type == "SELF", chat.id == selectedChatId)
        val names = typingNames(state.typingUntil[chat.id].orEmpty().keys.toList(), chat.participants)
        val typing = typingLabel(names, chat.type == "DIRECT" || chat.type == "SECRET", state.typingStrings)
        val p = Theme.palette
        // #258: черновик — вместо превью последнего сообщения («Черновик:» — красным, как в Telegram).
        val draft = if (typing == null && chat.type != "SECRET") ru.spiritus.android.core.Drafts.get(context, vm.api.server?.id, chat.id) else null
        // #263: медиа без подписи — векторная иконка вместо эмодзи.
        val icon = if (typing == null && draft == null) chatPreviewIcon(chat) else null
        row.preview.text = when {
            typing != null -> typing
            draft != null -> {
                val label = context.getString(R.string.chat_draft_label)
                android.text.SpannableStringBuilder(label).append(' ').append(draftPreview(draft)).apply {
                    setSpan(android.text.style.ForegroundColorSpan(p.danger), 0, label.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            icon != null -> withLeadingIcon(icon, stripPreviewEmoji(chatPreview(context, chat, selfId)), row.preview.textSize, p.muted)
            else -> chatPreview(context, chat, selfId)
        }
        row.preview.setTextColor(if (typing != null) p.link else p.muted)
        if (!full) return
        val other = chat.otherParticipant(selfId)
        row.title.text = chatTitle(context, chat, selfId)
        // #692: значок бота / галочка системного аккаунта (только при features.bots).
        val botPeer = vm.botsEnabled.value && chat.type == "DIRECT" && other != null && (other.isBot || other.isSystem)
        row.title.setNameBadge(botPeer && other?.isBot == true, botPeer && other?.isSystem == true, p.link, botPeer)
        row.time.text = formatChatListTime(chat.lastMessage?.createdAt, localeOf(context))
        row.avatar.cornerRadius = -1f
        when (chat.type) {
            "SELF" -> row.avatar.setIcon(R.drawable.ic_bookmark, SAVED_AVATAR_COLOR)
            "DIRECT", "SECRET" -> row.avatar.set(other?.displayName ?: row.title.text.toString(), other?.userId ?: chat.id,
                ru.spiritus.android.ui.Images.versioned(other?.avatarUrl?.let { vm.api.absoluteUrl(it) }, other?.updatedAt), scope)
            else -> row.avatar.set(row.title.text.toString(), chat.id,
                ru.spiritus.android.ui.Images.versioned(chat.avatarUrl?.let { vm.api.absoluteUrl(it) }, chat.updatedAt), scope)
        }
        row.avatar.setOnline((chat.type == "DIRECT" || chat.type == "SECRET") && other?.online == true)
        row.channelIcon.visible = chat.type == "CHANNEL"
        row.mutedIcon.visible = chat.isMuted()
        val ticks = chatListTicks(chat.lastMessage, selfId, chat.type)
        row.ticks.visible = ticks != null
        if (ticks != null) {
            row.ticks.setImageResource(if (ticks == ChatListTicks.READ) R.drawable.ic_done_all else R.drawable.ic_check)
            row.ticks.imageTintList = android.content.res.ColorStateList.valueOf(if (ticks == ChatListTicks.READ) p.accent else p.muted)
        }
        val unread = chat.unreadCount.toInt()
        val mentions = chat.mentionUnreadCount.toInt()
        val badgeText = when {
            mentions > 0 && (chat.type == "GROUP" || chat.type == "CHANNEL") -> "@$mentions"
            unread > 0 -> if (unread > 999) "999+" else unread.toString()
            else -> null
        }
        row.badge.visible = badgeText != null
        row.badge.text = badgeText
        val muted = chat.isMuted()
        row.badge.background = roundRect(if (muted) p.muted else p.accent, 11f.dp)
        row.badge.setTextColor(if (muted) p.bg else p.onAccent)
        row.pinIcon.visible = chat.isPinned && badgeText == null
        row.avatar.setBadge(if (mode == ChatListMode.COLLAPSED) unread else 0)
        row.setOnClickListener { if (chat.forum) callbacks.openTopics(chat.id) else callbacks.openChat(chat.id) }
        row.setOnLongClickListener { showMenu(chat); true }
        row.contentDescription = row.title.text
    }

    /**
     * #158/#261: горизонтальный свайп по ленте переключает папки (Все → папки → «Без папки»).
     * Лента едет за пальцем; хватает четверти ширины или быстрого жеста. Новая папка въезжает
     * с той стороны, куда тянули; у крайней папки лента пружинит обратно.
     */
    private inner class FolderSwipeFrame(context: Context) : FrameLayout(context) {
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var velocity: android.view.VelocityTracker? = null
        /** #352: незавершённое переключение (уезд ещё идёт) — новое касание доводит его сразу. */
        private var switching: (() -> Unit)? = null

        private fun enabled() = showTabs && state.folders.isNotEmpty() && mode != ChatListMode.COLLAPSED
        private fun target(step: Int): String? {
            val order = folderSwipeOrder(state.folders.map { it.id })
            val next = nextFolderKey(order, state.selectedFolder, step)
            return if (next == state.selectedFolder) UNCHANGED else next
        }
        private val content: View get() = getChildAt(0)

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (!enabled()) return false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x; downY = ev.y; dragging = false
                    velocity?.recycle(); velocity = android.view.VelocityTracker.obtain().also { it.addMovement(ev) }
                    settle()
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(ev)
                    val dx = ev.x - downX
                    if (abs(dx) > slop && abs(dx) > abs(ev.y - downY) * 1.5f) {
                        dragging = true
                        downX = ev.x - dx
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(ev)
            velocity?.addMovement(ev)
            val dx = ev.x - downX
            val step = if (dx < 0) +1 else -1
            val hasNext = target(step) !== UNCHANGED
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    content.translationX = if (hasNext) dx else dx * 0.25f
                    content.alpha = 1f - (abs(content.translationX) / width.coerceAtLeast(1)) * 0.4f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    velocity?.recycle(); velocity = null
                    val commit = ev.actionMasked == MotionEvent.ACTION_UP && hasNext &&
                        (abs(dx) > width / 4f || (abs(vx) > 800f && abs(dx) > slop * 2 && (vx < 0) == (dx < 0)))
                    if (commit) switchAnimated(step) else content.animate().translationX(0f).alpha(1f).setDuration(160).start()
                }
            }
            return true
        }

        /** Уехать в сторону жеста, сменить папку и въехать с другой стороны. */
        fun switchAnimated(step: Int) {
            val next = target(step)
            if (next === UNCHANGED) return
            switchTo(next, step > 0)
        }

        /**
         * #352: касание во время анимации. Отменённая анимация не вызывает withEndAction — раньше папка не менялась,
         * а лента оставалась сдвинутой и прозрачной («диалоги не отображаются»). Теперь переключение доводится
         * сразу, лента — на месте и видима; следующий жест считается от новой папки.
         */
        private fun settle() {
            val pending = switching
            content.animate().cancel()
            if (pending != null) { switching = null; pending() }
            content.translationX = 0f
            content.alpha = 1f
        }

        fun switchTo(next: String?, forward: Boolean) {
            val step = if (forward) 1 else -1
            val w = width.toFloat()
            lateinit var finishOut: () -> Unit
            finishOut = {
                content.translationX = if (step > 0) w * 0.35f else -w * 0.35f
                // #299: въезд — только когда адаптер применил список новой папки; раньше въезжала старая
                // папка и подменялась на лету (или подмена терялась при быстрых переключениях).
                val slideIn = {
                    list.scrollToPosition(0)
                    // #352: палец уже ведёт ленту — въезд не перебивает жест
                    if (!dragging) content.animate().translationX(0f).alpha(1f).setDuration(180)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
                }
                afterCommit = slideIn
                state.selectedFolder = next
                // Список не изменился (пустые папки) — commit-колбэка не будет; запасной запуск.
                postDelayed({ if (afterCommit === slideIn) runAfterCommit() }, 300)
            }
            switching = finishOut
            content.animate().translationX(if (step > 0) -w else w).alpha(0f).setDuration(140).withEndAction {
                if (switching === finishOut) { switching = null; finishOut() }
            }.start()
        }
    }

    companion object {
        /** Маркер «соседней папки нет» (null — валидный ключ «Все»). */
        private val UNCHANGED: String? = String(charArrayOf('\u0000'))
        /** Цвет строки «Комментарии канала» из макета. */
        private const val COMMENTS_AVATAR_COLOR = 0xFF6B4A9E.toInt()
        private const val PAYLOAD_TYPING = "typing"
        private const val PAYLOAD_SELECTION = "selection"
        private val DIFF = object : DiffUtil.ItemCallback<Any>() {
            override fun areItemsTheSame(a: Any, b: Any) = key(a) == key(b)
            @SuppressLint("DiffUtilEquals") // обе модели — data class
            override fun areContentsTheSame(a: Any, b: Any) = a == b
            private fun key(x: Any) = when (x) { is ChatResponse -> x.id; is CommentThreadResponse -> "comments:${x.chatId}"; else -> x.toString() }
        }
    }
}

/** Строка ленты: аватар 52 (планшет 48), имя 16/600, время, превью 14 muted, бейдж 22. */
@SuppressLint("ViewConstructor")
class ChatRow(context: Context) : LinearLayout(context) {
    /** #45: связь «канал → его комментарии» в ленте: у канала линия уходит вниз, у комментариев — приходит сверху. */
    enum class Tree { NONE, PARENT, CHILD }
    private var mode = ChatListMode.PHONE
    var tree = Tree.NONE
        set(v) { if (field != v) { field = v; applyTree() } }
    var treeColor = 0
        set(v) { if (field != v) { field = v; treePaint.color = v; invalidate() } }
    private val treePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 2f.dp; strokeCap = android.graphics.Paint.Cap.ROUND
    }
    private val treePath = android.graphics.Path()
    val avatar = AvatarView(context, 52.dp)
    lateinit var title: TextView
    lateinit var time: TextView
    lateinit var preview: TextView
    lateinit var badge: TextView
    lateinit var channelIcon: ImageView
    lateinit var mutedIcon: ImageView
    lateinit var pinIcon: ImageView
    lateinit var ticks: ImageView
    private lateinit var textCol: LinearLayout
    private var saved = false
    private var selected = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 70.dp
        setPadding(16.dp, 0, 16.dp, 0)
        // Бейдж свёрнутой ленты выступает за край аватарки.
        clipChildren = false
        clipToPadding = false
        addView(avatar, LayoutParams(52.dp, 52.dp))
        textCol = vbox(0, WRAP) {
            weight = 1f
            margins(start = 12.dp)
            hbox {
                title = text(null, Type.RowTitle) { singleLine() }
                title.weight = 1f
                (title.layoutParams as LayoutParams).width = 0
                channelIcon = icon(R.drawable.ic_channel, 16.dp, { it.muted }) { margins(start = 4.dp) }
                mutedIcon = icon(R.drawable.ic_bell_off, 15.dp, { it.muted }) { margins(start = 4.dp) }
                ticks = icon(R.drawable.ic_done_all, 16.dp, { it.muted }) { margins(start = 6.dp) }
                time = text(null, Type.Caption) { color { it.muted }; margins(start = 6.dp) }
            }
            hbox {
                margins(top = 4.dp)
                preview = text(null, Type.Preview) { singleLine(); color { it.muted } }
                preview.weight = 1f
                (preview.layoutParams as LayoutParams).width = 0
                pinIcon = icon(R.drawable.ic_pin, 16.dp, { it.muted }) { margins(start = 8.dp) }
                badge = text(null, Type.Badge) {
                    gravity = Gravity.CENTER
                    minWidth = 22.dp
                    minHeight = 22.dp
                    setPadding(6.dp, 0, 6.dp, 0)
                    margins(start = 8.dp)
                }
            }
        }
        themed { p -> applyBg(p) }
    }

    fun setMode(m: ChatListMode) {
        if (m == mode) return
        mode = m
        val tablet = m != ChatListMode.PHONE
        minimumHeight = if (tablet) 66.dp else 70.dp
        setPadding(if (tablet) 12.dp else 16.dp, 0, if (tablet) 12.dp else 16.dp, 0)
        textCol.visible = m != ChatListMode.COLLAPSED
        gravity = if (m == ChatListMode.COLLAPSED) Gravity.CENTER else Gravity.CENTER_VERTICAL
        applyTree()
    }

    private val baseAvatar get() = if (mode != ChatListMode.PHONE) 48.dp else 52.dp
    private val treeShown get() = tree != Tree.NONE && mode != ChatListMode.COLLAPSED

    /** Строка комментариев — с отступом под аватаркой канала и аватаркой поменьше. */
    private fun applyTree() {
        val child = tree == Tree.CHILD && mode != ChatListMode.COLLAPSED
        avatar.layoutParams = (avatar.layoutParams as LayoutParams).apply {
            width = if (child) 40.dp else baseAvatar; height = width
            marginStart = if (child) baseAvatar / 2 + 12.dp else 0
        }
        setWillNotDraw(!treeShown)
        invalidate()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if (!treeShown) return
        val x = paddingLeft + baseAvatar / 2f
        treePath.reset()
        if (tree == Tree.PARENT) {
            treePath.moveTo(x, avatar.bottom + 2f.dp)
            treePath.lineTo(x, height.toFloat())
        } else {
            val cy = (avatar.top + avatar.bottom) / 2f
            val r = 10f.dp
            treePath.moveTo(x, 0f)
            treePath.lineTo(x, cy - r)
            treePath.quadTo(x, cy, x + r, cy)
            treePath.lineTo(avatar.left - 4f.dp, cy)
        }
        canvas.drawPath(treePath, treePaint)
    }

    fun bindBackground(saved: Boolean, selected: Boolean) {
        this.saved = saved; this.selected = selected
        applyBg(Theme.palette)
    }

    private fun applyBg(p: ru.spiritus.android.ui.kit.Palette) {
        val fill = when {
            selected -> p.soft
            saved -> p.saved
            else -> 0
        }
        background = rippleBg(if (fill != 0) android.graphics.drawable.ColorDrawable(fill) else null, 0f, p.ripple)
        isClickable = true
    }
}

/** #263: векторная иконка в начале строки превью — по высоте текста, цветом текста. */
private fun ChatListPane.withLeadingIcon(icon: Int, text: String, textSizePx: Float, tint: Int): CharSequence {
    val d = androidx.core.content.ContextCompat.getDrawable(context, icon)?.mutate() ?: return text
    val size = (textSizePx * 1.15f).toInt()
    d.setBounds(0, 0, size, size)
    d.setTint(tint)
    return android.text.SpannableStringBuilder("\u00A0 ").append(text).apply {
        setSpan(android.text.style.ImageSpan(d, android.text.style.DynamicDrawableSpan.ALIGN_BOTTOM), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
