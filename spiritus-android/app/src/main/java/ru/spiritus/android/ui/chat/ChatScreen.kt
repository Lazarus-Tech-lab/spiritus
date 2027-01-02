package ru.spiritus.android.ui.chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import ru.spiritus.android.core.Drafts
import ru.spiritus.android.ui.stickers.bindSticker
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.ChatScrollStore
import ru.spiritus.android.core.ActiveReply
import ru.spiritus.android.core.ForceReply
import ru.spiritus.android.core.PanelMode
import ru.spiritus.android.core.ReplyKeyboard
import ru.spiritus.android.core.activeReplyMarkup
import ru.spiritus.android.core.MAX_MESSAGE_LENGTH
import ru.spiritus.android.core.MAX_QUOTE_CHARS
import ru.spiritus.android.core.MessageQuote
import ru.spiritus.android.core.RichKind
import ru.spiritus.android.core.ScrollAnchor
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.core.cache.PendingAttachment
import ru.spiritus.android.core.splitMessage
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SendOutcome
import ru.spiritus.android.data.SendSpec
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.MediaCompress
import ru.spiritus.android.ui.MessageAction
import ru.spiritus.android.ui.MessageActionContext
import ru.spiritus.android.ui.SidePanelOwner
import ru.spiritus.android.ui.TypingStrings
import ru.spiritus.android.ui.WaveformCodec
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.availableMessageActions
import ru.spiritus.android.ui.chats.chatTitle
import ru.spiritus.android.ui.filterMentionCandidates
import ru.spiritus.android.ui.findActiveMention
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.formatDateOnly
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.openFile
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.imeHeight
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.imeSmoothPadding
import ru.spiritus.android.ui.kit.reapplyInsets
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.previewCaptionFromInput
import ru.spiritus.android.ui.RestrictionKind
import ru.spiritus.android.ui.canPostInTopic
import ru.spiritus.android.ui.restrictionBlocks
import ru.spiritus.android.ui.restrictionText
import ru.spiritus.android.ui.reactionAfterPick
import ru.spiritus.android.ui.requiresSecureFlag
import ru.spiritus.android.ui.saveAttachmentToDevice
import ru.spiritus.android.ui.setSecureWindow
import ru.spiritus.android.ui.toggle
import ru.spiritus.android.ui.typingLabel
import ru.spiritus.android.ui.typingNames
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.setNameBadge
import ru.spiritus.android.ui.withMyReaction
import ru.spiritus.android.ui.PendingShare
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * Экран чата на View (#253, макет §2.2–2.5): шапка, закреплённое сообщение, лента, поле ввода,
 * запись голосовых и кружков, меню сообщения с реакциями, мультивыбор, вложения.
 */
class ChatScreen(private val chatId: String, private var highlightId: String?, private val topicId: String? = null, private val topicGeneral: Boolean = false) : AppScreen(), SidePanelOwner {
    override val dest: Dest get() = Dest.Chat(chatId, null, topicId, topicGeneral)
    /** #424: в ленте темы отправка уходит в тему; в General — без topicId (сервер кладёт в General). */
    private val sendTopicId: String? get() = if (timeline.topicGeneral) null else topicId
    private val scrollKey: String get() = if (topicId == null) chatId else "$chatId:$topicId"

    private lateinit var timeline: ChatTimeline
    private lateinit var input: RichInput
    private lateinit var voice: VoiceRecorder
    private lateinit var video: VideoNoteRecorder
    private lateinit var env: BubbleEnv
    private lateinit var adapter: ChatAdapter
    private lateinit var list: RecyclerView
    private lateinit var widthTracker: ListWidthTracker
    private lateinit var lm: LinearLayoutManager
    private lateinit var composer: ComposerView
    private lateinit var header: LinearLayout
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionTitle: TextView
    private lateinit var selectionForward: View
    private lateinit var selectionDelete: View
    private lateinit var avatar: AvatarView
    private lateinit var callButton: ImageView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var loadingBar: ProgressBar
    private lateinit var pinnedBar: LinearLayout
    private lateinit var keyWarningBar: LinearLayout
    private lateinit var pinnedText: TextView
    private lateinit var placeholder: FrameLayout
    private lateinit var scrollDown: ImageView
    private lateinit var panel: FrameLayout
    private lateinit var mentions: LinearLayout
    /** #692: подсказки команд ботов («/»), команды чата и карточка «Начать». */
    private lateinit var commandsPanel: LinearLayout
    /** #709: панель inline-результатов («@bot запрос») и её контроллер. */
    private lateinit var inlinePanel: InlinePanelView
    private lateinit var inline: InlineController
    private var inlineSending = false
    private var chatSeenForPanels = false
    private var botCommands: List<ru.spiritus.android.data.BotCommandResponse> = emptyList()
    private var botCommandsFor: String? = null
    private val startCard by lazy { BotStartCard(context).apply { onStart = { startBot() } } }
    private lateinit var hintOverlay: LinearLayout // #510
    private val hintDebounce = ru.spiritus.android.core.HintDebounce()
    private lateinit var stickerHints: android.widget.HorizontalScrollView
    private lateinit var stickerPanel: android.widget.ScrollView // #462
    private var stickerPanelFor: String? = null
    private var stickerPanelDismissed: String? = null
    private var stickerMineOnly = false
    private var stickerHintsFor: String? = null
    private lateinit var root: FrameLayout
    private var videoOverlay: VideoNoteOverlay? = null

    private lateinit var scheduled: ScheduledMessages
    private var replyTo: MessageResponse? = null
    /** #288: своё сообщение, которое правим в поле ввода; текст, набранный до правки, вернём после. */
    private var editing: MessageResponse? = null
    private var draftBeforeEdit: String = ""
    private var selectedIds: Set<String> = emptySet()
    private var textSelectId: String? = null
    private var highlighted: String? = null
    /** #160: какую часть подсвеченного сообщения показать (текст, смещение); null — весь пузырь. */
    private var highlightedQuote: Pair<String?, Int?>? = null
    private var pendingQuote: Pair<String?, Int?>? = null
    /** #160: фрагмент чужого сообщения [msgId], привязанный к ответу (не для SECRET). */
    private class ReplyQuote(val msgId: String, val text: String, val offset: Int?)
    private var replyQuote: ReplyQuote? = null
    private fun activeQuote(): ReplyQuote? = replyQuote?.takeIf { it.msgId == replyTo?.id && chat?.type != "SECRET" }
    private var panelOpen = false
    /** #708: что в слоте панели — эмодзи/стикеры или клавиатура бота. */
    private var panelMode = PanelMode.EMOJI
    private var messagePanel: MessagePanel? = null
    private var botKeyboardView: BotKeyboardView? = null
    /** #708: активная reply-разметка бота и id её сообщения; кэш по ленте (пересчёт только при смене списка). */
    private var botReply: ActiveReply? = null
    private var botReplyId: String? = null
    private var botReplyKey: List<Any?>? = null
    /** Id разметки, для которой уже решали «открыть сама». */
    private var botReplyShownId: String? = null
    /** Колонка экрана (лента, поле ввода, панель) — её нижний отступ следует за клавиатурой (#257). */
    private lateinit var column: LinearLayout
    private var textSending = false
    private var sending = false
    private var holdCancelled = false
    private var holdLocked = false
    private var lastStartAskedPermission = false
    private var outboxRows: List<OutboxEntry> = emptyList()
    private var outboxProgress: Map<String, Float> = emptyMap()
    /** #259: строки, ушедшие на сервер, — до появления сообщения в ленте (не дольше [SENT_ROW_HOLD_MS]). */
    private val sentRows = LinkedHashMap<String, Pair<OutboxEntry, Long>>()
    /** Отменённые и удалённые вручную — не держим. */
    private val cancelledRows = HashSet<String>()
    private var lastMessageId: String? = null
    private var positionRestored = false
    private var fullListHeight = 0
    private var recordMode = "voice"
    private var reactionRecents: List<String> = emptyList()
    private var reactionSet: List<String> = emptyList()
    private var scrollOnKeyboard = true
    /** #317: подсказки стикеров включены в настройках. */
    private var stickerHintsOn = true
    // #461: строка подсказок эмодзи (слово/текстовка/:name:), автозамена, скрытие по Back.
    private var emojiSuggestOn = true
    private var emojiAutoOn = false
    private var suggestDismissed: String? = null
    private var suggestVisible = false
    private var autoReplacing = false
    private lateinit var chatBackground: ru.spiritus.android.ui.widgets.BackgroundView
    private var typingStrings: TypingStrings? = null

    private val selfId: String? get() = vm.selfUser.value?.id
    private val chat get() = timeline.chat

    override fun build(): View {
        timeline = ChatTimeline(vm, chatId, context, scope, topicId, topicGeneral)
        input = RichInput(context)
        voice = VoiceRecorder(context, scope) { msg -> app.toast(msg) }
        video = VideoNoteRecorder(context, scope) { msg -> app.toast(msg) }
        env = BubbleEnv(vm, scope,
            // #286: удержание медиа в пузыре (фото, видео, стикер, кружок) — как удержание сообщения.
            onLongClick = { v -> generateSequence(v) { it.parent as? View }.firstOrNull { it is MessageView }?.let { (it as MessageView).longPress() } },
            onImageClick = { att -> openImage(att) },
            onOpenStickerPack = { pid -> openStickerPack(pid) })
        env.onOpenVideo = { path -> app.overlays.show(VideoPlayerOverlay(context, scope, path)) }
        adapter = ChatAdapter(env, messageActions, outboxActions) { m, item ->
            MessageBindState(chat, selfId, item.highlighted, item.selected, selectedIds.isNotEmpty(), m.id == textSelectId,
                widthTracker.width(),
                !timeline.isSecretChat && (chat?.type == "SELF" || chat?.type == "CHANNEL"),
                quoteText = if (item.highlighted) highlightedQuote?.first else null,
                quoteOffset = if (item.highlighted) highlightedQuote?.second else null)
        }
        typingStrings = context.resources.let { res ->
            TypingStrings(
                plain = res.getString(R.string.chat_typing),
                named = { name -> res.getString(R.string.chat_typing_named, name) },
                pair = { a, b -> res.getString(R.string.chat_typing_two, a, b) },
                more = { name, n -> res.getQuantityString(R.plurals.chat_typing_and_more, n, name, n) },
                someone = res.getString(R.string.chat_typing_someone),
            )
        }
        root = FrameLayout(context)
        column = context.vbox { themed { p -> setBackgroundColor(p.chatBg) } }
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        buildHeader(column)
        buildPinned(column)
        buildKeyWarning(column)
        buildList(column)
        scheduled = ScheduledMessages(context, scope, app.overlays, { vm.api }, chatId) { app.toast(it) }
        scheduled.buildBar(column)
        buildComposer(column)
        // #257: нижний отступ — плавно вместе с клавиатурой; панель эмодзи считается занятым местом,
        // поэтому при смене «панель ⇄ клавиатура» поле ввода не прыгает.
        column.imeSmoothPadding(reserved = { if (panel.visibility == View.VISIBLE) panel.layoutParams.height else 0 }) { ime, animating ->
            // Панель держит место, пока клавиатура не выедет целиком, — потом убираем её.
            if (closingPanel && !animating && ime > 0) finishPanelClose()
        }
        return root
    }

    // ---------- Шапка ----------

    private fun buildHeader(column: LinearLayout) {
        val box = column.vbox {
            bg { it.bg }
            insetsPadding(top = true)
        }
        header = box.hbox {
            minimumHeight = 60.dp
            pad(4.dp, 0, 4.dp, 0)
            if (!app.isTablet) iconButton(R.drawable.ic_back, context.getString(R.string.common_back), { it.text }) { close() }
            else add(View(context), 16.dp, 1)
            avatar = AvatarView(context, 40.dp)
            add(avatar, 40.dp, 40.dp) { margins(start = 4.dp, end = 10.dp) }
            vbox(0, WRAP) {
                weight = 1f
                title = text(null, Type.Toolbar) { singleLine() }
                subtitle = text(null, Type.Subtitle) { singleLine(); color { it.muted } }
                clickable(10f.dp) { openHeader() }
            }
            if (app.isTablet) iconButton(R.drawable.ic_panel, context.getString(R.string.redesign_attachments), { it.text }) { toggleSidePanel() }
            // #467: голосовой звонок — только в личном чате (DIRECT); кнопка показывается в renderHeader.
            callButton = iconButton(R.drawable.ic_call, context.getString(R.string.call_button), { it.text }) { startCall() }
            callButton.visibility = View.GONE
            iconButton(R.drawable.ic_search, context.getString(R.string.redesign_search_in_chat), { it.text }) { open(Dest.SearchInChat(chatId)) }
            iconButton(R.drawable.ic_more, context.getString(R.string.redesign_chat_menu), { it.text }) { showChatMenu() }
        }
        selectionBar = box.hbox {
            minimumHeight = 60.dp
            pad(4.dp, 0, 4.dp, 0)
            visibility = View.GONE
            iconButton(R.drawable.ic_close, context.getString(R.string.common_close), { it.text }) { setSelection(emptySet()) }
            selectionTitle = text(null, Type.Toolbar) { weight = 1f; margins(start = 8.dp) }
            selectionForward = iconButton(R.drawable.ic_forward, context.getString(R.string.chat_forward), { it.text }) { forwardSelected() }
            selectionDelete = iconButton(R.drawable.ic_trash, context.getString(R.string.common_delete), { it.danger }) { deleteSelected() }
        }
        loadingBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            themed { p -> indeterminateTintList = android.content.res.ColorStateList.valueOf(p.accent) }
            visibility = View.INVISIBLE
        }
        box.addView(loadingBar, LinearLayout.LayoutParams(MATCH, 3.dp))
        box.add(View(context), MATCH, 1) { bg { it.line } }
    }

    private fun buildPinned(column: LinearLayout) {
        pinnedBar = column.hbox {
            minimumHeight = 52.dp
            pad(16.dp, 0, 4.dp, 0)
            bg { it.bg }
            visibility = View.GONE
            add(View(context), 3.dp, 34.dp) { themed { p -> background = roundRect(p.brand, 2f.dp) } }
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 10.dp)
                text(context.getString(R.string.chat_pinned_message), Type.Section) { color { it.link } }
                pinnedText = text(null, Type.Preview) { singleLine() }
            }
            iconButton(R.drawable.ic_unpin, context.getString(R.string.chat_unpin_message), { it.muted }) { unpinMessage() }
            clickable { pinnedForFeed()?.let { jumpTo(it.id) } }
        }
        column.add(View(context), MATCH, 1) { bg { it.line } }
    }

    /** #29: плашка «ключ собеседника изменился» в секретном чате — ведёт на экран проверки. */
    private fun buildKeyWarning(column: LinearLayout) {
        keyWarningBar = column.hbox {
            minimumHeight = 48.dp
            pad(16.dp, 8.dp, 16.dp, 8.dp)
            themed { p -> setBackgroundColor(p.bg) }
            visibility = View.GONE
            text(context.getString(R.string.secret_key_changed_warning), Type.Preview) {
                weight = 1f
                themed { p -> setTextColor(p.danger) }
            }
            clickable { open(Dest.SecretKeyVerify(chatId)) }
        }
    }

    private fun renderKeyWarning() {
        val session = timeline.secretSession
        keyWarningBar.visible = timeline.isSecretChat && timeline.secretKey != null && session?.keyChanged(chatId) == true
    }

    // ---------- Лента ----------

    private fun buildList(column: LinearLayout) {
        val box = FrameLayout(context)
        column.addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f))
        // #318: фон чата (свой или общий) под лентой; без фона — цвет темы.
        chatBackground = ru.spiritus.android.ui.widgets.BackgroundView(context).apply { themed { p -> fallbackColor = p.chatBg } }
        box.addView(chatBackground, FrameLayout.LayoutParams(MATCH, MATCH))
        lm = LinearLayoutManager(context).apply { stackFromEnd = true }
        list = RecyclerView(context).apply {
            layoutManager = lm
            adapter = this@ChatScreen.adapter
            itemAnimator = null
            clipToPadding = false
            setPadding(0, 8.dp, 0, 8.dp)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (lm.findFirstVisibleItemPosition() <= 2 && timeline.messages.isNotEmpty()) timeline.loadOlder()
                    scrollDown.visible = canScrollVertically(1) && this@ChatScreen.adapter.itemCount > 0
                }
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_IDLE) saveAnchor()
                }
            })
            // #302: тап по ленте сворачивает панель смайлов/стикеров (касание дальше идёт сообщениям как обычно).
            val tapDetector = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: android.view.MotionEvent): Boolean { if (panelOpen) setPanel(false); return false }
            })
            addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: android.view.MotionEvent): Boolean { tapDetector.onTouchEvent(e); return false }
            })
            widthTracker = ListWidthTracker(this).also { it.attach() }
            // #71/#211: открылась клавиатура (лента сжалась ≥120 dp) — к последнему сообщению.
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val h = bottom - top; val old = oldBottom - oldTop
                if (h > fullListHeight) fullListHeight = h
                val keyboard = rootView.imeHeight() > 0
                if (old > 0 && h < old && keyboard && scrollOnKeyboard && selectedIds.isEmpty() && fullListHeight - h >= 120.dp) {
                    post { scrollToBottom(false) }
                }
            }
        }
        SwipeToReply.attach(list) { pos -> (adapter.currentList.getOrNull(pos) as? ChatItem.Msg)?.m?.takeIf { canReply(it) }?.let { setReply(it) } }
        box.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        placeholder = FrameLayout(context)
        box.addView(placeholder, FrameLayout.LayoutParams(MATCH, MATCH))
        scrollDown = ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron_down)
            scaleType = ImageView.ScaleType.CENTER
            elevation = 4f.dp
            contentDescription = context.getString(R.string.chat_scroll_down)
            themed { p -> background = oval(p.bg); imageTintList = android.content.res.ColorStateList.valueOf(p.text) }
            setOnClickListener { scrollToBottom(true) }
            visibility = View.GONE
        }
        box.addView(scrollDown, FrameLayout.LayoutParams(44.dp, 44.dp, Gravity.BOTTOM or Gravity.END).apply { setMargins(16.dp, 16.dp, 16.dp, 16.dp) })
        // #330/#431: мини-плеер голосового поверх ленты (голосовое из другого чата открывает тот чат). Не в колонке:
        // иначе при появлении плеер сжимает ленту и фон «прыгает»; ленте добавляется верхний отступ на высоту плеера.
        val voiceBar = VoicePlayerBar(context) { id -> if (id != chatId) open(Dest.Chat(id)) }
        voiceBar.elevation = 2f.dp
        box.addView(voiceBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        fun applyTop(h: Int) { val pad = 8.dp + h; if (list.paddingTop != pad) list.setPadding(0, pad, 0, 8.dp) }
        voiceBar.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ -> applyTop(if (v.visibility == View.VISIBLE) bottom - top else 0) }
        voiceBar.onHidden = { applyTop(0) }
    }

    private fun buildComposer(column: LinearLayout) {
        composer = ComposerView(context, input, composerActions)
        mentions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        composer.extras.addView(mentions, LinearLayout.LayoutParams(MATCH, WRAP))
        commandsPanel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        composer.extras.addView(commandsPanel, LinearLayout.LayoutParams(MATCH, WRAP))
        inlinePanel = InlinePanelView(context)
        composer.extras.addView(inlinePanel, LinearLayout.LayoutParams(MATCH, WRAP))
        inline = InlineController(scope, vm.api, chatId) { ui ->
            inlinePanel.render(ui, scope, { it -> vm.api.inlinePreviewUrl(it.queryId, it.result.id).takeIf { _ -> it.result.previewUrl != null } },
                { pickInline(it) }, { inline.loadMore() }, { start -> openInlineBotPm(ui.botUsername, start) })
        }
        stickerPanel = android.widget.ScrollView(context).apply { isVerticalScrollBarEnabled = false; visibility = View.GONE }
        stickerHints = android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; visibility = View.GONE }
        // #510: подсказки — оверлей поверх ленты, привязан к верху Composer; высота ленты не меняется,
        // пустые области не перехватывают касания (контейнер WRAP_CONTENT у нижнего края).
        hintOverlay = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        hintOverlay.addView(stickerPanel, LinearLayout.LayoutParams(MATCH, WRAP))
        hintOverlay.addView(stickerHints, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(hintOverlay, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        composer.addOnLayoutChangeListener { _, _, top, _, _, _, _, _, _ ->
            val lp = hintOverlay.layoutParams as FrameLayout.LayoutParams
            val m = (root.height - top).coerceAtLeast(0)
            if (lp.bottomMargin != m) { lp.bottomMargin = m; hintOverlay.layoutParams = lp }
        }
        column.addView(composer, LinearLayout.LayoutParams(MATCH, WRAP))
        panel = FrameLayout(context).apply { visibility = View.GONE }
        column.addView(panel, LinearLayout.LayoutParams(MATCH, 300.dp))
        input.onLinkRequest = { a, b ->
            app.overlays.prompt(context, context.getString(R.string.fmt_link_title), "", context.getString(R.string.fmt_link_hint),
                context.getString(R.string.fmt_link_apply), android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_CLASS_TEXT) { url ->
                if (url.isNotBlank()) input.applyFormat(RichKind.LINK, url.trim(), a, b)
                true
            }
        }
        input.view.onMedia = { uris -> onMediaReceived(uris) }
        input.view.setOnFocusChangeListener { _, has -> if (has && panelOpen) closePanelForKeyboard() }
        // #708: поле уже в фокусе (кнопка-сетка прячет IME, но не снимает фокус) — тап по нему возвращает системную клавиатуру.
        input.view.setOnClickListener { if (panelOpen && panelMode == PanelMode.BOT) { closePanelForKeyboard(); input.focusAndShowKeyboard() } }
    }

    // ---------- Жизненный цикл ----------

    private var started = false

    override fun onShown() {
        if (!started) start()
        vm.setOpenChat(chatId)
        renderKeyWarning() // #29: вернулись с экрана проверки ключа
        timeline.visible = true // #326: дослать отметку прочтения, отложенную, пока чат был скрыт
    }

    private fun start() {
        started = true
        // #258: черновик этого чата — в поле ввода (если там ничего не набрано).
        if (input.markdown().isBlank()) Drafts.get(context, vm.api.server?.id, chatId, topicId)?.let { input.setMarkdown(it) }
        timeline.start()
        if (chat?.type != "SECRET") scheduled.refresh()
        voice.attachEffects()
        video.attachEffects(context as LifecycleOwner)
        voice.onSend = { f, d, lv -> enqueueMedia(f, "audio/mp4", "VOICE", d.coerceAtLeast(1), WaveformCodec.encode(lv)) }
        voice.setSending = { sending = it; renderComposer() }
        video.onSend = { f, d -> enqueueMedia(f, "video/mp4", "VIDEO_MESSAGE", d.coerceIn(1, 180), null) }
        video.setSending = { sending = it; renderVideo() }
        VoicePlayer.onFinished = { finished -> playNextVoice(finished) }
        watch(timeline) { render() }
        watch(input) { onInputChanged() }
        watch(voice) { renderComposer() }
        watch(video) { renderVideo() }
        vm.repo.outboxVersion.watch {
            val fresh = vm.repo.outboxForChat(chatId, sendTopicId, topicScoped = topicId != null)
            // #259: ушедшая на сервер строка держит место, пока в ленте не появится само сообщение
            // (источники обновляются независимо — иначе на кадр пропадали оба и лента «подпрыгивала»).
            val now = System.currentTimeMillis()
            for (old in outboxRows) if (fresh.none { it.id == old.id } && old.status != OutboxEntry.STATUS_ERROR && old.id !in cancelledRows) sentRows[old.id] = old to now
            outboxRows = fresh
            renderList()
            launch { kotlinx.coroutines.delay(SENT_ROW_HOLD_MS + 50); renderList() }
        }
        vm.repo.uploadProgress.watch { outboxProgress = it; renderList() }
        vm.recordMode.watch { recordMode = it; renderComposer() }
        vm.settings.reactionRecents.watch { reactionRecents = it }
        vm.settings.reactionSet.watch { reactionSet = it }
        vm.settings.scrollOnKeyboard.watch { scrollOnKeyboard = it }
        vm.backgrounds.watch { bindBackground() }
        vm.settings.emojiSuggest.watch { emojiSuggestOn = it; resetStickerHints() }
        vm.settings.emojiAutoReplace.watch { emojiAutoOn = it }
        vm.settings.stickerHints.watch { stickerHintsOn = it; resetStickerHints() }
        vm.settings.stickerHintsMineOnly.watch { stickerMineOnly = it; resetStickerHints() }
        vm.settings.autoDownload.watch { env.autoConfig = it }
        SseHub.connectionState.watch { renderHeader() }
        // Своё «печатает…»: не чаще раза в 4 с, пока меняется текст.
        var lastTyping = 0L
        var lastText = ""
        input.observe {
            val t = input.text
            if (t == lastText) return@observe
            lastText = t
            val c = chat ?: return@observe
            if (c.type == "SELF" || c.canPost == false || t.isBlank()) return@observe
            val now = System.currentTimeMillis()
            if (now - lastTyping >= 4_000) { lastTyping = now; launch { runCatching { vm.api.sendTyping(chatId) } } }
        }
        // «Поделиться» в этот чат (#2.3): медиа — в окно отправки, текст — в поле.
        PendingShare.takeFor(chatId)?.let { share ->
            if (share.uris.isNotEmpty()) openPreview(share.uris, share.text ?: "")
            else if (!share.text.isNullOrBlank()) input.setPlain(share.text)
        }
        // Первая встреча с кнопкой записи: тап/удержание.
        val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("record_hint_shown", false)) launch {
            delay(800)
            if (chat?.canPost != false) { prefs.edit().putBoolean("record_hint_shown", true).apply(); app.toast(string(R.string.record_first_hint)) }
        }
    }

    override fun onHidden() {
        timeline.visible = false // #326: скрытый чат не читаем
        saveAnchor()
        saveDraftNow()
        if (VoicePlayer.onFinished != null) VoicePlayer.onFinished = null
    }

    override fun onDestroy() {
        saveDraftNow()
        setSecureWindow(context as? android.app.Activity, false)
        // #330: голосовое доигрывает и вне чата (мини-плеер); SECRET — останавливаем вместе с экраном.
        if (timeline.isSecretChat) VoicePlayer.stop()
        voice.release()
        video.release()
        vm.setOpenChat(null)
    }

    /** Порядок «Назад» задан в [ru.spiritus.android.core.ChatBack] (подсказки → панель → клавиатура/правка/ответ → экран). */
    override fun onBack(): Boolean {
        val videoActive = videoOverlay != null && (video.state == "holding" || video.state == "locked" || video.state == "preview")
        val voiceActive = voice.state == "locked" || voice.state == "preview"
        return when (ru.spiritus.android.core.ChatBack.next(videoActive, voiceActive, selectedIds.isNotEmpty(), panelOpen && panelMode == PanelMode.EMOJI, stickerPanel.visible, suggestVisible, editing != null, panelOpen && panelMode == PanelMode.BOT)) {
            ru.spiritus.android.core.BackStep.VIDEO -> { video.discard(); true }
            ru.spiritus.android.core.BackStep.VOICE -> { voice.discard(); true }
            ru.spiritus.android.core.BackStep.SELECTION -> { setSelection(emptySet()); true }
            ru.spiritus.android.core.BackStep.PANEL, ru.spiritus.android.core.BackStep.BOT_KEYBOARD -> { setPanel(false); true }
            ru.spiritus.android.core.BackStep.STICKER_PANEL -> { // #462: Back скрывает панель стикеров (и строку эмодзи под ней)
                stickerPanelDismissed = stickerPanelFor; stickerPanel.visible = false
                if (suggestVisible) { suggestDismissed = stickerHintsFor; suggestVisible = false; stickerHints.visible = false }
                true
            }
            ru.spiritus.android.core.BackStep.EMOJI_SUGGEST -> { // #461: Back скрывает строку подсказок эмодзи
                suggestDismissed = stickerHintsFor; suggestVisible = false
                stickerHints.visible = false; true
            }
            ru.spiritus.android.core.BackStep.EDITING -> { cancelEditing(); true }
            ru.spiritus.android.core.BackStep.NONE -> false
        }
    }

    override val swipeBack: Boolean get() = voice.state == "idle" && video.state == "idle"

    /** Планшет: вложения чата (медиа / файлы / ссылки) в правой панели, макет §2.10. */
    private var sidePane: ChatMediaPane? = null

    private fun toggleSidePanel() {
        if (sidePane != null) { app.showSidePanel(null); sidePane = null; return }
        val key = if (timeline.isSecretChat) timeline.secretKey else null
        val pane = ChatMediaPane(context, vm, scope,
            onOpenImage = { a, all -> showMediaViewer(all, a, key) },
            onOpenFile = { a -> launch { runCatching { openFile(context, downloadPossiblyDecrypted(context, vm, a.id, a.fileName.ifBlank { a.id }, key), a.contentType) } } })
        pane.secretKey = key
        pane.setChat(chatId)
        sidePane = pane
        val col = context.vbox {
            bg { it.bg }
            hbox {
                minimumHeight = 56.dp
                pad(16.dp, 0, 4.dp, 0)
                text(context.getString(R.string.redesign_attachments), Type.Toolbar) { weight = 1f }
                iconButton(R.drawable.ic_close, context.getString(R.string.common_close), { it.text }) { app.showSidePanel(null); sidePane = null }
            }
            addView(ScrollView(context).apply { isFillViewport = true; addView(pane) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        app.showSidePanel(col)
    }

    override fun onSidePanelClosed() { sidePane = null }

    // ---------- Отрисовка ----------

    private fun render() {
        setSecureWindow(context as? android.app.Activity, timeline.isSecretChat)
        bindBackground() // #405: фон чата от администратора приходит со сведениями о чате
        renderHeader()
        renderPinned()
        renderKeyWarning()
        renderList()
        renderComposer()
    }

    private var boundBackground: ru.spiritus.android.core.ChatBackgroundSpec? = null
    private var backgroundBound = false

    /** Фон: свой → от администратора чата (#405) → общий; перепривязка только при смене. */
    private fun bindBackground() {
        val spec = vm.backgroundFor(chatId, chat)
        if (backgroundBound && spec == boundBackground) return
        backgroundBound = true; boundBackground = spec
        chatBackground.bind(spec, scope)
    }

    private fun renderHeader() {
        val c = chat
        val p = Theme.palette
        val other = c?.otherParticipant(selfId)
        val tp = timeline.topic
        title.text = if (tp != null) tp.title else c?.let { chatTitle(context, it, selfId) } ?: ""
        when (c?.type) {
            null -> {}
            "SELF" -> avatar.setIcon(R.drawable.ic_bookmark, ru.spiritus.android.ui.widgets.SAVED_AVATAR_COLOR)
            "DIRECT", "SECRET" -> avatar.set(other?.displayName ?: title.text.toString(), other?.userId ?: c.id,
                Images.versioned(other?.avatarUrl?.let { vm.api.absoluteUrl(it) }, other?.updatedAt), scope)
            else -> avatar.set(title.text.toString(), c.id, Images.versioned(c.avatarUrl?.let { vm.api.absoluteUrl(it) }, c.updatedAt), scope)
        }
        val botsOn = vm.botsEnabled.value
        val botPeer = botsOn && c?.type == "DIRECT" && other != null && (other.isBot || other.isSystem)
        title.setNameBadge(botPeer && other?.isBot == true, botPeer && other?.isSystem == true, p.link, botPeer)
        val typing = typingLabel(typingNames(timeline.typingUserIds, c?.participants), c?.type == "DIRECT" || c?.type == "SECRET", typingStrings!!)
        val conn = SseHub.connectionState.value
        // #261: при плохой связи явно показываем, что идёт подключение или обновление ленты.
        val (text, accent) = when {
            conn != SseConnectionState.CONNECTED && conn == SseConnectionState.CONNECTING -> string(R.string.redesign_connecting) to false
            conn == SseConnectionState.DISCONNECTED && !vm.isLoggedIn.value -> string(R.string.redesign_connecting) to false
            typing != null -> typing to true
            timeline.loading && timeline.messages.isNotEmpty() -> string(R.string.redesign_updating) to false
            // #334: «🎵 Исполнитель — Трек» вместо «в сети/был(а)»
            // #692: у бота и системного аккаунта нет «был в сети».
            botPeer && other?.isSystem == true -> string(R.string.bot_system_label) to false
            botPeer -> string(R.string.bot_label) to false
            c?.type == "DIRECT" && other?.nowPlaying != null -> string(R.string.now_playing_status, other.nowPlaying) to false
            c?.type == "DIRECT" -> (other?.let { presence(it.online, it.lastSeenAt) } ?: "") to (other?.online == true)
            c?.type == "GROUP" && tp != null -> chatTitle(context, c, selfId) to false
            c?.type == "GROUP" -> string(R.string.chat_group_members, c.participants.size) to false
            c?.type == "CHANNEL" -> string(R.string.chat_channel_subscribers) to false
            else -> "" to false
        }
        callButton.visible = c?.type == "DIRECT" && other != null && !botPeer
        loadBotCommandsIfNeeded()
        // #709: черновик «@bot q» подставлен до загрузки чата (inlineAllowed был false) — один раз пересчитать панели.
        if (c != null && !chatSeenForPanels && ::mentions.isInitialized) { chatSeenForPanels = true; renderMentions() }
        subtitle.text = text
        subtitle.visible = text.isNotEmpty()
        subtitle.setTextColor(if (accent) p.link else p.muted)
        loadingBar.visibility = if (timeline.loading || timeline.loadingOlder || conn == SseConnectionState.CONNECTING) View.VISIBLE else View.INVISIBLE
    }

    /** #467: RECORD_AUDIO — в момент нажатия; идёт другой звонок — просто вернуться к нему. */
    private fun startCall(video: Boolean = false) {
        val c = chat ?: return
        val other = c.otherParticipant(selfId) ?: return
        val calls = (context.applicationContext as ru.spiritus.android.SpiritusApp).container.calls
        if (calls.isBusy()) { open(Dest.Call); return }
        val mic = android.Manifest.permission.RECORD_AUDIO
        val cam = android.Manifest.permission.CAMERA
        app.requestPermissions(arrayOf(mic), R.string.perm_mic_denied, { AppPermissions.has(context, mic) }) { ok ->
            if (!ok) return@requestPermissions
            val photo = Images.versioned(other.avatarUrl?.let { vm.api.absoluteUrl(it) }, other.updatedAt)
            fun go(withVideo: Boolean) {
                calls.startOutgoing(c.id, other.userId, other.displayName, photo, withVideo)
                open(Dest.Call)
            }
            if (!video || AppPermissions.has(context, cam)) { go(video); return@requestPermissions }
            // #598: видео-перезвон — CAMERA в момент нажатия; отказ — звоним голосом.
            app.requestPermissions(arrayOf(cam), R.string.perm_camera_call_denied, { AppPermissions.has(context, cam) }) { camOk ->
                if (!camOk) app.toast(string(R.string.perm_camera_call_denied))
                go(camOk)
            }
        }
    }

    private fun presence(online: Boolean, lastSeen: String?): String =
        if (online) string(R.string.presence_online)
        else lastSeen?.let { formatChatListTime(it, localeOf(context)) }?.takeIf { it.isNotBlank() }?.let { string(R.string.presence_last_seen, it) }
            ?: string(R.string.presence_offline)

    /** #424: в ленте темы закреп из другой темы не показываем. */
    private fun pinnedForFeed(): MessageResponse? =
        chat?.pinnedMessage?.takeIf { ru.spiritus.android.ui.topicMatches(topicId, timeline.topicGeneral, it.topicId) }

    private fun renderPinned() {
        val pm = pinnedForFeed()
        pinnedBar.visible = pm != null && chat?.type != "COMMENTS"
        pinnedText.text = pm?.let { TextStyles.preview(it.body.orEmpty()).ifBlank { string(R.string.chat_attachment) } }
    }

    private fun renderList() {
        if (!isBuilt) return
        val msgs = timeline.displayMessages
        decideUnreadBoundary(msgs)
        val items = ArrayList<ChatItem>(msgs.size + outboxRows.size + 8)
        if (timeline.loadingOlder) items += ChatItem.Older
        var prevDay: LocalDate? = null
        val locale = localeOf(context)
        for (m in msgs) {
            val day = ru.spiritus.android.ui.parseInstant(m.createdAt)?.atZone(ZoneId.systemDefault())?.toLocalDate()
            if (day != null && day != prevDay) {
                items += ChatItem.Date(dayLabel(day, m.createdAt, locale))
                prevDay = day
            }
            items += ChatItem.Msg(m, highlighted == m.id, m.id in selectedIds)
        }
        ru.spiritus.android.ui.unreadDividerIndex(items.map { it.key }, unreadBoundary)?.let { items.add(it, ChatItem.UnreadDivider) }
        for (row in outboxRows) items += ChatItem.Outbox(row, outboxBody(row), outboxProgress[row.id])
        // Отправленные строки, чьих сообщений ещё нет в ленте (#259).
        val now = System.currentTimeMillis()
        val iter = sentRows.entries.iterator()
        while (iter.hasNext()) {
            val (row, at) = iter.next().value
            val body = outboxBody(row)?.trim()
            val arrived = msgs.any { m ->
                m.senderId == selfId && (ru.spiritus.android.ui.parseInstant(m.createdAt)?.toEpochMilli() ?: 0) >= row.createdAt - 60_000 &&
                    (body.isNullOrEmpty() || m.body?.trim() == body)
            }
            if (arrived || now - at > SENT_ROW_HOLD_MS) iter.remove()
            else items += ChatItem.Outbox(row, outboxBody(row), null)
        }
        val wasAtBottom = !list.canScrollVertically(1)
        adapter.submitList(items) { afterListChanged(msgs, wasAtBottom); openMenu?.let { mn -> list.post { mn.refresh() } } }
        placeholder.removeAllViews()
        when {
            timeline.loading && msgs.isEmpty() && outboxRows.isEmpty() -> placeholder.addView(context.progress(), FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            timeline.errorText != null && timeline.messages.isEmpty() ->
                placeholder.addView(context.emptyState(timeline.errorText!!, string(R.string.common_retry)) { timeline.retry() })
            msgs.isEmpty() && outboxRows.isEmpty() && botStartPeer() != null -> {
                val bot = botStartPeer()!!
                startCard.bind(bot.displayName, bot.username, bot.userId, Images.versioned(bot.avatarUrl?.let { vm.api.absoluteUrl(it) }, bot.updatedAt), scope, bot.botDescription)
                (startCard.parent as? android.view.ViewGroup)?.removeView(startCard)
                placeholder.addView(startCard, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            }
            msgs.isEmpty() && outboxRows.isEmpty() -> placeholder.addView(context.emptyState(string(R.string.chat_empty_title),
                if (chat?.type != "SELF" && chat?.type != "CHANNEL") string(R.string.chat_greet_button) else null) {
                input.setPlain(string(R.string.greet_text)); input.focusAndShowKeyboard()
            })
        }
        placeholder.visible = placeholder.childCount > 0
        Theme.apply(placeholder)
        // #692: переписка с ботом уже есть, а пришла ссылка ?start=payload — не теряем payload, предлагаем «Начать».
        if ((msgs.isNotEmpty() || outboxRows.isNotEmpty()) && !payloadPrompted && BotStart.payload(chatId) != null && botStartPeer() != null) {
            payloadPrompted = true
            app.overlays.show(ru.spiritus.android.ui.kit.Dialog(context, string(R.string.bot_start), string(R.string.bot_start_hint),
                buttons = listOf(string(R.string.bot_start) to { startBot(); true })))
        }
    }

    private var payloadPrompted = false

    /** #692: собеседник-бот в пустом личном чате (не системный аккаунт) — показываем карточку «Начать». */
    private fun botStartPeer(): ru.spiritus.android.data.ParticipantResponse? {
        val c = chat ?: return null
        if (!vm.botsEnabled.value || c.type != "DIRECT") return null
        return c.otherParticipant(selfId)?.takeIf { it.isBot }
    }

    private fun dayLabel(day: LocalDate, iso: String, locale: java.util.Locale): String {
        val today = LocalDate.now()
        return when (day) {
            today -> if (locale.language == "ru") "Сегодня" else "Today"
            today.minusDays(1) -> if (locale.language == "ru") "Вчера" else "Yesterday"
            else -> formatDateOnly(iso, locale)
        }
    }

    /** #679: граница непрочитанного зафиксирована (один раз при входе) — новые сообщения её не сдвигают. */
    private var boundaryDecided = false
    private var unreadBoundary: String? = null
    private var entryScrolled = false
    /** Открыто на конкретном сообщении (поиск/закреп/ответ) — входную прокрутку не делаем, чтобы не перебить jumpTo. */
    private val openedAtMessage = highlightId != null

    /**
     * #349/#679: первое непрочитанное фиксируем один раз, когда первая загрузка завершена. Чат — по моей отметке
     * прочтения из свежих сведений (кэш устаревает), тема — по счётчику непрочитанных, снятому до отметки прочтения.
     */
    private fun decideUnreadBoundary(msgs: List<MessageResponse>) {
        if (boundaryDecided || !timeline.entryDone || msgs.isEmpty()) return
        boundaryDecided = true
        unreadBoundary = when {
            topicId != null -> timeline.entryTopicUnread?.let { ru.spiritus.android.ui.firstUnreadIdByCount(msgs, selfId, it) }
            !timeline.chatFresh -> null
            else -> {
                val readAt = timeline.chat?.participants?.firstOrNull { it.userId == selfId }?.lastReadAt
                ru.spiritus.android.ui.firstUnreadId(msgs, selfId, readAt)
            }
        }
    }

    /**
     * #679: прокрутка при входе. Есть непрочитанные — к низу, а если они не помещаются на экран, то полоска у верха;
     * нет непрочитанных, но пришло новое с момента ухода — вниз, иначе сохранённая позиция (#152).
     */
    private fun entryScroll(msgs: List<MessageResponse>) {
        if (entryScrolled || !boundaryDecided) return
        entryScrolled = true
        if (openedAtMessage) return
        if (unreadBoundary != null) {
            if (adapter.currentList.none { it is ChatItem.UnreadDivider }) return
            scrollToBottom(false)
            list.post {
                val idx = adapter.currentList.indexOfFirst { it is ChatItem.UnreadDivider }
                if (idx >= 0 && !ru.spiritus.android.ui.unreadFitsOnScreen(lm.findFirstCompletelyVisibleItemPosition(), idx)) lm.scrollToPositionWithOffset(idx, 0)
            }
        } else if (ChatScrollStore.load(context, scrollKey) != null &&
            ru.spiritus.android.ui.hasNewSinceLeave(ChatScrollStore.loadLastSeen(context, scrollKey), msgs.lastOrNull()?.id)) {
            scrollToBottom(false)
        }
    }

    /** Прокрутка после смены ленты: первая загрузка — к сохранённой позиции (#152), новое — вниз. */
    private fun afterListChanged(msgs: List<MessageResponse>, wasAtBottom: Boolean) {
        scrollAfterChange(msgs, wasAtBottom)
        entryScroll(msgs)
    }

    private fun scrollAfterChange(msgs: List<MessageResponse>, wasAtBottom: Boolean) {
        val target = highlightId
        if (target != null && !timeline.loading) {
            if (msgs.any { it.id == target }) { highlightId = null; jumpTo(target, pendingQuote); pendingQuote = null }
            else if (!timeline.reachedStart) timeline.loadOlder()
            else { highlightId = null; pendingQuote = null }
        }
        val last = msgs.lastOrNull() ?: return
        if (last.id == lastMessageId) return
        val first = lastMessageId == null
        lastMessageId = last.id
        if (first) {
            val anchor = ChatScrollStore.load(context, scrollKey)
            val idx = anchor?.let { a -> adapter.currentList.indexOfFirst { it is ChatItem.Msg && it.m.id == a.messageId } }?.takeIf { it >= 0 }
            if (idx != null) lm.scrollToPositionWithOffset(idx, anchor.offset) else scrollToBottom(false)
            positionRestored = true
        } else if (last.senderId == selfId || wasAtBottom) {
            scrollToBottom(true)
        }
        // #349: по кэшу не отмечаем — иначе сервер прочитает всё до того, как узнаем границу непрочитанного.
        if (timeline.chatFresh) timeline.markReadUpTo(last.createdAt)
    }

    private fun scrollToBottom(smooth: Boolean) {
        val n = adapter.itemCount
        if (n == 0) return
        if (smooth && n - lm.findLastVisibleItemPosition() < 20) list.smoothScrollToPosition(n - 1)
        else {
            list.scrollToPosition(n - 1)
            // #248: элемент выше окна scrollToPosition выравнивает по верху — у длинного сообщения
            // был виден только его начало. Докручиваем до самого низа (RecyclerView сам упрётся в конец).
            list.post { if (list.canScrollVertically(1)) list.scrollBy(0, 1_000_000) }
        }
    }

    private fun saveAnchor() {
        if (!positionRestored || !isBuilt) return
        val pos = lm.findFirstVisibleItemPosition()
        val cur = adapter.currentList
        var ap = pos
        while (ap in cur.indices && cur[ap] !is ChatItem.Msg && ap < pos + 3) ap++
        val item = cur.getOrNull(ap) as? ChatItem.Msg
        val offset = lm.findViewByPosition(ap)?.top ?: 0
        ChatScrollStore.saveLastSeen(context, scrollKey, timeline.displayMessages.lastOrNull()?.id)
        ChatScrollStore.save(context, scrollKey, if (list.canScrollVertically(1) && item != null) ScrollAnchor(item.m.id, offset) else null)
    }

    private fun jumpTo(id: String, quote: Pair<String?, Int?>? = null) {
        val idx = adapter.currentList.indexOfFirst { it is ChatItem.Msg && it.m.id == id }
        if (idx < 0) {
            if (!timeline.reachedStart) { highlightId = id; pendingQuote = quote; timeline.loadOlder() }
            return
        }
        lm.scrollToPositionWithOffset(idx, list.height / 3)
        highlighted = id
        highlightedQuote = quote
        renderList()
        launch { delay(if (quote != null) 3000 else 2500); if (highlighted == id) { highlighted = null; highlightedQuote = null; renderList() } }
    }

    private fun renderComposer() {
        val c = chat
        val tp = timeline.topic
        val topicOpen = tp == null || canPostInTopic(c?.role, tp.createdBy, selfId, tp.general, tp.closed)
        val mine = c?.myRestrictions(selfId)
        val muted = mine != null && !mine.canSendMessages
        val canPost = (c?.canPost ?: true) && topicOpen && !muted
        composer.visible = selectedIds.isEmpty()
        composer.setReadOnly(!canPost, when {
            muted && mine != null -> restrictionText(context, RestrictionKind.MESSAGES, mine)
            topicOpen -> string(R.string.chat_readonly_channel)
            else -> string(R.string.topic_closed_hint)
        })
        updateBotReply(canPost)
        val ph = if (c?.type == "CHANNEL" || editing != null || !canPost) "" else when (val m = botReply?.markup) {
            is ReplyKeyboard -> m.placeholder
            is ForceReply -> m.placeholder
            else -> ""
        }
        composer.setHint(ph.ifEmpty { string(if (c?.type == "CHANNEL") R.string.redesign_new_post else R.string.chat_message_hint) })
        renderBotKeyboardButton()
        val canSend = input.text.isNotBlank() || editing != null
        composer.setSendMode(canSend, textSending, recordMode)
        composer.button.holding = voice.state == "holding"
        composer.renderVoice(voice, sending, holdCancelled)
        val len = input.markdown().length
        composer.setCounter(if (len > MAX_MESSAGE_LENGTH * 9 / 10) string(R.string.compose_length_counter, len, MAX_MESSAGE_LENGTH) else null)
        val ed = editing
        if (ed != null) composer.setReply(ed, string(R.string.chat_editing), replySnippet(context, ed.toPreview()), editing = true)
        else {
            val rp = replyTo
            composer.setReply(rp, rp?.let { string(R.string.reply_to_name, replyAuthor(context, it.toPreview(), c, selfId)) } ?: "",
                activeQuote()?.text?.lineSequence()?.firstOrNull()?.trim()?.let { TextStyles.preview(it) }
                    ?: rp?.let { replySnippet(context, it.toPreview()) } ?: "")
        }
    }

    // ---------- Правка своего сообщения в поле ввода (#288) ----------

    private fun startEditing(m: MessageResponse) {
        if (editing == null) draftBeforeEdit = input.markdown()
        editing = m
        replyTo = null
        input.setMarkdown(m.body.orEmpty())
        renderComposer()
        input.focusAndShowKeyboard()
    }

    /** Выйти из правки: вернуть в поле то, что было набрано до неё. */
    private fun cancelEditing() {
        if (editing == null) return
        editing = null
        input.setMarkdown(draftBeforeEdit)
        draftBeforeEdit = ""
        renderComposer()
    }

    private fun saveEditing() {
        val m = editing ?: return
        val body = input.markdown().trim()
        if (body.isEmpty() || textSending) return
        if (body == m.body.orEmpty().trim()) { cancelEditing(); return }
        textSending = true
        renderComposer()
        launch {
            runCatching { vm.api.editMessage(chatId, m.id, body) }
                .onSuccess { timeline.replace(it); cancelEditing() }
                .onFailure { app.toast(apiErrorText(context, it)) }
            textSending = false
            renderComposer()
        }
    }

    private fun MessageResponse.toPreview() = ru.spiritus.android.data.ReplyPreview(id, senderId,
        chat?.participants?.firstOrNull { it.userId == senderId }?.displayName, body, null, attachments.firstOrNull()?.kind, deleted)

    // ---------- Черновик (#258) ----------

    private var draftJob: kotlinx.coroutines.Job? = null

    /** Сохранить черновик через паузу в наборе (каждая буква не пишет на диск). */
    private fun scheduleDraftSave() {
        if (!started) return
        draftJob?.cancel()
        draftJob = launch { kotlinx.coroutines.delay(400); saveDraftNow() }
    }

    private fun saveDraftNow() {
        if (!started) return
        draftJob?.cancel()
        // #288: во время правки в поле — текст сообщения, черновиком остаётся набранное до неё.
        val md = if (timeline.isSecretChat) "" else if (editing != null) draftBeforeEdit else input.markdown()
        Drafts.set(context, vm.api.server?.id, chatId, md, topicId)
    }

    private fun onInputChanged() {
        hintDebounce.onText(input.text.toString(), android.os.SystemClock.uptimeMillis())
        autoReplaceOnSpace()
        scheduleDraftSave()
        renderComposer()
        renderMentions()
        renderStickerHints()
    }

    /** #461: автозамена точной текстовки / `:name:` на эмодзи — после пробела (токен перед ним) и при отправке. */
    private fun autoReplaceOnSpace() {
        val t = input.text.toString()
        val prev = prevInputText
        prevInputText = t
        if (!emojiAutoOn || autoReplacing) return
        val c = input.selectionStart
        if (!ru.spiritus.android.core.EmojiSuggest.isSpaceTyped(prev, t, c)) return // #498: только ввод пробела
        val ranges = ru.spiritus.android.core.EmojiSuggest.autoReplaceRanges(t, ru.spiritus.android.ui.EmojiDict.get(context), c - 1)
        if (ranges.isEmpty()) return
        autoReplacing = true
        try { input.replaceRanges(ranges) } finally { autoReplacing = false; prevInputText = input.text.toString() }
    }

    private var prevInputText = ""

    private fun autoReplaceOnSend() {
        if (!emojiAutoOn) return
        val ranges = ru.spiritus.android.core.EmojiSuggest.autoReplaceRanges(input.text.toString(), ru.spiritus.android.ui.EmojiDict.get(context))
        input.replaceRanges(ranges)
    }

    /** #461: подсказки эмодзи по слову перед курсором (+ свои смайлики по эмодзи перед курсором, #319). */
    private fun renderEmojiSuggest(text: String, cursor: Int): Boolean {
        val trig = if (emojiSuggestOn) ru.spiritus.android.core.EmojiSuggest.triggerBeforeCursor(text, cursor) else null
        val inline = if (trig == null && stickerHintsOn) ru.spiritus.android.ui.emojiBeforeCursor(text, cursor) else null
        if (trig == null && inline == null) return false
        val secret = timeline.isSecretChat
        if (secret && trig == null) return false
        val key = if (trig != null) "t:${trig.start}:${trig.word}" else "c:$inline"
        if (key == stickerHintsFor) return true
        stickerHintsFor = key
        suggestVisible = false
        stickerHints.removeAllViews()
        stickerHints.visible = false
        if (key == suggestDismissed) return true
        launch {
            awaitHintDelay()
            if (stickerHintsFor != key) return@launch
            val customs = if (secret) emptyList() else ru.spiritus.android.ui.StickerEmojiIndex.allCustoms(vm)
            val items: List<ru.spiritus.android.core.EmojiSuggestion> = if (trig != null) {
                val dict = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ru.spiritus.android.ui.EmojiDict.get(context) }
                val recents = runCatching { vm.settings.emojiRecents.first() }.getOrDefault(emptyList())
                ru.spiritus.android.core.EmojiSuggest.rank(dict, trig, recents, customs)
            } else {
                ru.spiritus.android.ui.StickerEmojiIndex.customFor(vm, inline!!).map { (packId, st) ->
                    ru.spiritus.android.core.EmojiSuggestion.Custom(ru.spiritus.android.core.CustomCandidate(packId, st.id, st.name.orEmpty(), listOf(inline), st.keywords))
                }
            }
            if (stickerHintsFor != key || items.isEmpty()) return@launch
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(12.dp, 4.dp, 12.dp, 4.dp) }
            for (sg in items) {
                when (sg) {
                    is ru.spiritus.android.core.EmojiSuggestion.Standard -> row.addView(android.widget.TextView(context).apply {
                        this.text = sg.emoji; textSize = 26f; gravity = android.view.Gravity.CENTER
                        setOnClickListener {
                            val e = sg.emoji
                            if (trig != null) input.replaceRangeWithText(trig.start, trig.end, e)
                            launch { runCatching { vm.settings.pushEmojiRecent(e) } }
                        }
                    }, LinearLayout.LayoutParams(40.dp, 40.dp).apply { marginEnd = 8.dp })
                    is ru.spiritus.android.core.EmojiSuggestion.Custom -> {
                        val c = sg.item
                        row.addView(android.widget.ImageView(context).apply {
                            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            contentDescription = c.name
                            setOnClickListener {
                                if (trig != null) input.replaceRangeWithCustomEmoji(trig.start, trig.end, c.primary, c.packId, c.stickerId)
                                else input.replaceBeforeCursorWithCustomEmoji(inline!!.length, inline, c.packId, c.stickerId)
                            }
                            bindSticker(scope, vm, c.packId, c.stickerId)
                        }, LinearLayout.LayoutParams(40.dp, 40.dp).apply { marginEnd = 8.dp })
                    }
                }
            }
            stickerHints.removeAllViews() // #510: две корутины с одним ключом — HorizontalScrollView держит одного ребёнка
            stickerHints.addView(row)
            stickerHints.themed { p -> setBackgroundColor(p.surf) }
            stickerHints.visible = true
            fadeIn(stickerHints)
            suggestVisible = true
        }
        return true
    }

    /** #510: ждём, пока с последнего изменения текста пройдёт [ru.spiritus.android.core.HintDebounce.DELAY_MS]. */
    private suspend fun awaitHintDelay() {
        while (true) {
            val r = hintDebounce.remaining(android.os.SystemClock.uptimeMillis())
            if (r <= 0) return
            kotlinx.coroutines.delay(r)
        }
    }

    /** #510: короткое появление (fade + сдвиг), раскладку не затрагивает — оверлей. */
    private fun fadeIn(v: View) {
        v.alpha = 0f; v.translationY = 8.dp.toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(120).start()
    }

    /**
     * #462: панель стикеров над строкой эмодзи — когда всё поле одно слово или один эмодзи (#169).
     * #461 (+#319): слово/текстовка/:name: перед курсором и свои смайлики по эмодзи — строка эмодзи под панелью.
     */
    private fun renderStickerHints() {
        renderStickerPanel()
        // Упоминания «@» (#25) разбираются отдельно: для них триггер эмодзи null.
        if (renderEmojiSuggest(input.text.toString(), input.selectionStart)) return
        suggestVisible = false
        if (stickerHintsFor != null) {
            stickerHintsFor = null
            stickerHints.removeAllViews()
            stickerHints.visible = false
        }
    }

    private fun resetStickerHints() { stickerHintsFor = "\u0000"; stickerPanelFor = "\u0000"; renderStickerHints() }

    private fun renderStickerPanel() {
        val q = if (timeline.isSecretChat || !stickerHintsOn || editing != null) null
        else ru.spiritus.android.core.StickerHints.query(input.text.toString())
        val key = q?.let { "$it|$stickerMineOnly" }
        if (key == stickerPanelFor) return
        if (key != stickerPanelDismissed && key != "\u0000") stickerPanelDismissed = null // новый запрос — Back больше не действует
        stickerPanelFor = key
        stickerPanel.removeAllViews()
        stickerPanel.visible = false
        if (q == null || key == stickerPanelDismissed) return
        launch {
            awaitHintDelay()
            if (stickerPanelFor != key) return@launch
            val dict = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ru.spiritus.android.ui.EmojiDict.get(context) }
            val emojis = ru.spiritus.android.core.StickerHints.emojisFor(q, dict)
            if (emojis.isEmpty()) return@launch
            val cands = ru.spiritus.android.ui.StickerEmojiIndex.hintCandidates(vm, !stickerMineOnly)
            val recents = runCatching { vm.settings.stickerRecents.first() }.getOrDefault(emptyList())
            val favs = runCatching { vm.settings.stickerFavorites.first() }.getOrDefault(emptyList())
            val items = ru.spiritus.android.core.StickerHints.select(cands, emojis, recents, favs, stickerMineOnly)
            if (stickerPanelFor != key || items.isEmpty()) return@launch
            val cell = 72.dp
            val width = stickerPanel.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
            val cols = ((width - 16.dp) / cell).coerceAtLeast(3)
            val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(8.dp, 4.dp, 8.dp, 4.dp) }
            for (chunk in items.chunked(cols)) {
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                for (st in chunk) row.addView(android.widget.ImageView(context).apply {
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    setPadding(4.dp, 4.dp, 4.dp, 4.dp)
                    contentDescription = st.emojis.firstOrNull()
                    setOnClickListener {
                        launch { runCatching { vm.settings.pushStickerRecent("${st.packId}:${st.stickerId}") } }
                        input.clear(); sendSticker(st.stickerId)
                    }
                    setOnLongClickListener { previewHintSticker(st); true }
                    bindSticker(scope, vm, st.packId, st.stickerId)
                }, LinearLayout.LayoutParams(0, cell, 1f))
                // Неполный ряд добиваем пустышками, чтобы ячейки не растягивались.
                repeat(cols - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, cell, 1f)) }
                grid.addView(row, LinearLayout.LayoutParams(MATCH, cell))
            }
            val rows = (items.size + cols - 1) / cols
            val h = minOf(cell * 7 / 4, rows * cell + 8.dp) // 1,75 ряда: нижний ряд виден наполовину — видно, что листается
            stickerPanel.removeAllViews() // ScrollView держит одного ребёнка; параллельные корутины одного ключа
            stickerPanel.addView(grid)
            stickerPanel.layoutParams = (stickerPanel.layoutParams as LinearLayout.LayoutParams).apply { height = h }
            stickerPanel.themed { p -> setBackgroundColor(p.surf) }
            stickerPanel.scrollTo(0, 0)
            stickerPanel.visible = true
            fadeIn(stickerPanel)
        }
    }

    /** #462: долгое нажатие — крупное превью с кнопкой «Отправить». */
    private fun previewHintSticker(st: ru.spiritus.android.core.HintSticker) {
        app.overlays.show(ru.spiritus.android.ui.kit.Dialog(context, null, null, body = {
            val iv = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
            addView(iv, LinearLayout.LayoutParams(MATCH, 220.dp))
            iv.bindSticker(scope, vm, st.packId, st.stickerId)
        }, buttons = listOf(string(R.string.common_send) to {
            launch { runCatching { vm.settings.pushStickerRecent("${st.packId}:${st.stickerId}") } }
            input.clear(); sendSticker(st.stickerId); true
        })))
    }

    /** #27: подсказки участников при вводе «@» — только в группах и каналах. */
    private fun renderMentions() {
        val c = chat
        mentions.removeAllViews()
        // #709: панели не пересекаются — режим решает одна функция (INLINE > COMMAND > MENTION).
        val mode = ru.spiritus.android.core.composerPanelMode(
            input.text, input.selectionStart, panelOpen, inlineAllowed(), botCommands.isNotEmpty(), c?.type == "GROUP" || c?.type == "CHANNEL")
        if (::inline.isInitialized) {
            inline.update(if (mode == ru.spiritus.android.core.ComposerPanelMode.INLINE) ru.spiritus.android.core.parseInlineTrigger(input.text) else null)
        }
        val q = if (mode == ru.spiritus.android.core.ComposerPanelMode.MENTION) findActiveMention(input.text, input.selectionStart) else null
        val cands = if (q == null) emptyList() else filterMentionCandidates(c?.participants ?: emptyList(), selfId, q.query)
        mentions.visible = cands.isNotEmpty()
        for (pp in cands.take(5)) {
            mentions.hbox {
                minimumHeight = 52.dp
                pad(16.dp, 4.dp, 16.dp, 4.dp)
                val av = AvatarView(context, 36.dp)
                add(av, 36.dp, 36.dp)
                av.set(pp.displayName, pp.userId, Images.versioned(pp.avatarUrl?.let { vm.api.absoluteUrl(it) }, pp.updatedAt), scope)
                vbox(0, WRAP) {
                    weight = 1f; margins(start = 10.dp)
                    text(pp.displayName, Type.Tab) { singleLine() }
                    text("@${pp.username}", Type.Subtitle) { color { it.muted } }
                }
                clickable {
                    input.edit { replace(q!!.start, q.end, "@${pp.username} ") }
                }
            }
        }
        Theme.apply(mentions)
        renderCommands()
    }

    /** #708: пересчёт активной разметки бота — только при смене ленты/чата/фичи; сам открывает/закрывает клавиатуру. */
    private fun updateBotReply(canPost: Boolean) {
        botCanPost = canPost
        val msgs = timeline.displayMessages
        val c = chat
        val on = botsInChat()
        val key = listOf(System.identityHashCode(msgs), msgs.size, System.identityHashCode(c), on)
        if (key != botReplyKey) {
            botReplyKey = key
            val botIds = if (on) c!!.participants.filter { it.userId != selfId && (it.isBot || it.isSystem) }.mapTo(HashSet()) { it.userId } else emptySet()
            botReply = if (botIds.isEmpty()) null else activeReplyMarkup(msgs, { it.senderId in botIds }, { it.deleted }, { it.replyMarkup })
            botReplyId = botReply?.let { msgs[it.index].id }
        }
        val kb = botReply?.markup as? ReplyKeyboard
        if (kb == null || !canPost) {
            if (panelOpen && panelMode == PanelMode.BOT) setPanel(false)
            if (kb == null) botReplyShownId = null // писать нельзя — не «забываем» показанную, чтобы не открывать заново
            return
        }
        if (botReplyId != botReplyShownId) {
            botReplyShownId = botReplyId
            if (panelOpen && panelMode == PanelMode.BOT) setPanel(true, PanelMode.BOT) // новая раскладка
            else if (!panelOpen && !input.view.hasFocus() && editing == null && selectedIds.isEmpty() && voice.state == "idle") {
                input.hideKeyboard(); setPanel(true, PanelMode.BOT)
            }
        }
    }

    /** #708: писать в чат можно (не канал без прав, не закрытая тема) — иначе клавиатуры бота нет. */
    private var botCanPost = true

    private fun renderBotKeyboardButton() {
        val kb = botCanPost && botReply?.markup is ReplyKeyboard
        composer.setBotKeyboardButton(kb, panelOpen && panelMode == PanelMode.BOT)
    }

    private fun pressBotKey(label: String) {
        if (!botCanPost) return
        val kb = botReply?.markup as? ReplyKeyboard ?: return
        launch { sendNow(label, emptyList()) }
        if (kb.oneTime) setPanel(false)
    }

    private fun botsInChat(): Boolean {
        val c = chat ?: return false
        return vm.botsEnabled.value && (c.type == "DIRECT" || c.type == "GROUP") && c.participants.any { it.userId != selfId && (it.isBot || it.isSystem) }
    }

    /** #692: команды ботов чата грузим один раз на чат (при features.bots и наличии бота среди участников). */
    private fun loadBotCommandsIfNeeded() {
        if (!botsInChat()) {
            if (botCommands.isNotEmpty()) { botCommands = emptyList(); botCommandsFor = null; composer.setCommandsVisible(false) }
            return
        }
        if (botCommandsFor == chatId) return
        botCommandsFor = chatId
        launch {
            runCatching { vm.api.botCommands(chatId) }.onSuccess {
                botCommands = it
                composer.setCommandsVisible(it.isNotEmpty())
                renderCommands()
            }.onFailure { /* не повторяем запрос на каждой перерисовке шапки: botCommandsFor остаётся */ }
        }
    }

    /** #692: подсказки «/» по префиксу; закрыты при открытой панели эмодзи. */
    private fun renderCommands() {
        if (!::commandsPanel.isInitialized) return
        val prefix = if (!panelOpen && botCommands.isNotEmpty()) ru.spiritus.android.core.commandPrefix(input.text) else null
        val items = if (prefix == null) emptyList() else ru.spiritus.android.core.filterBotCommands(botCommands, prefix)
        renderBotCommands(commandsPanel, items, chat?.type != "DIRECT") { insert ->
            input.edit { replace(0, input.text.length, insert) }
        }
    }

    /** #709: inline-режим доступен: bots включены, не SECRET, не правка, писать можно (панель эмодзи/клавиатуры проверяет renderMentions). */
    private fun inlineAllowed(): Boolean =
        vm.botsEnabled.value && chat != null && chat?.type != "SECRET" && !timeline.isSecretChat && editing == null && botCanPost

    /** #709: тап по результату — прямой `inlineSend` (queryId живёт на сервере только в памяти, очередь не годится). */
    private fun pickInline(item: ru.spiritus.android.core.InlineItem) {
        if (inlineSending || !inlineAllowed()) return
        inlineSending = true
        launch {
            runCatching {
                vm.api.inlineSend(ru.spiritus.android.data.InlineSendRequest(item.queryId, item.result.id, chatId, sendTopicId, replyTo?.id))
            }.onSuccess { msg ->
                input.clear(); replyTo = null; renderComposer()
                timeline.append(msg); timeline.markReadUpTo(msg.createdAt)
            }.onFailure { app.toast(apiErrorText(context, it)) }
            inlineSending = false
        }
    }

    /** #709: switchPm — личка с ботом, `start` как payload «Начать». */
    private fun openInlineBotPm(botUsername: String, start: String?) {
        launch {
            runCatching {
                val bot = vm.api.searchUsers(botUsername).firstOrNull { it.isBot && it.username.equals(botUsername, ignoreCase = true) } ?: error("bot not found")
                val c = vm.api.createChat(ru.spiritus.android.data.CreateChatRequest(type = "DIRECT", participantIds = listOf(bot.id)))
                BotStart.setPayload(c.id, start)
                c.id
            }.onSuccess { open(Dest.Chat(it)) }
                .onFailure { app.toast(string(R.string.bot_link_not_found)) }
        }
    }

    /** #709: switch_inline_* — вставка в это поле или выбор чата с черновиком. */
    private fun onSwitchInline(m: MessageResponse, b: ru.spiritus.android.core.BotButton.SwitchInline) {
        val bot = m.viaBot?.username?.takeIf { it.isNotBlank() }
            ?: chat?.participants?.firstOrNull { it.userId == m.senderId }?.username?.takeIf { it.isNotBlank() } ?: return
        if (!vm.botsEnabled.value) return
        if (b.currentChat) {
            if (!inlineAllowed()) return
            input.edit { replace(0, input.text.length, ru.spiritus.android.core.inlineText(bot, b.query)) }
            input.view.setSelection(input.view.text?.length ?: 0)
            input.focusAndShowKeyboard()
        } else open(Dest.InlinePicker(bot, b.query))
    }

    /** #692: «Начать» — `/start` или `/start <payload>` из deep-link. */
    private fun startBot() {
        val text = BotStart.startText(BotStart.payload(chatId))
        // Пока /start в очереди, payload ещё не снят — не предлагать «Начать» повторно (дубль /start).
        payloadPrompted = true
        startCard.setBusy(true)
        launch {
            // payload снимаем только после успешной постановки в очередь — при ошибке он остаётся.
            if (sendNow(text, emptyList())) BotStart.consume(chatId)
            startCard.setBusy(false)
        }
    }

    private fun renderVideo() {
        val active = video.state == "holding" || video.state == "locked" || video.state == "preview"
        if (active && videoOverlay == null) {
            videoOverlay = VideoNoteOverlay(context, video, scope).also { root.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        } else if (!active && videoOverlay != null) {
            root.removeView(videoOverlay); videoOverlay = null
        }
        videoOverlay?.let { it.cancelled = holdCancelled; it.sending = sending; it.render() }
    }

    // ---------- Выбор ----------

    private fun setSelection(ids: Set<String>) {
        selectedIds = ids
        if (ids.isEmpty()) textSelectId = null
        header.visible = ids.isEmpty()
        selectionBar.visible = ids.isNotEmpty()
        selectionTitle.text = string(R.string.chat_selected_count, ids.size)
        val sel = timeline.displayMessages.filter { it.id in ids }
        selectionForward.visible = chat?.type != "SECRET"
        selectionDelete.visible = sel.any { canDelete(it) }
        renderComposer()
        renderList()
    }

    private fun forwardSelected() {
        val ok = timeline.displayMessages.filter { it.id in selectedIds && !it.deleted && it.nonce == null }
        if (ok.isEmpty()) { app.toast(string(R.string.chat_forward_unavailable)); return }
        setSelection(emptySet())
        open(Dest.ForwardPicker(chatId, ok.map { it.id }))
    }

    /** #274: своё — всегда, чужое — владелец/админ группы или канала. */
    private fun canDelete(m: MessageResponse) = ru.spiritus.android.ui.canDeleteMessage(m, selfId, timeline.chat?.type, timeline.chat?.role)

    private fun deleteSelected() {
        val own = timeline.displayMessages.filter { it.id in selectedIds && canDelete(it) }
        val skipped = selectedIds.size - own.size
        app.overlays.confirm(context, string(R.string.common_delete), string(R.string.chat_delete_selected_confirm, own.size), string(R.string.common_delete), danger = true) {
            setSelection(emptySet())
            launch {
                for (m in own) runCatching { vm.api.deleteMessage(chatId, m.id) }.onSuccess { timeline.replace(it) }.onFailure { app.toast(apiErrorText(context, it)) }
                if (skipped > 0) app.toast(string(R.string.chat_delete_own_only))
            }
        }
    }

    // ---------- Действия сообщения ----------

    private val messageActions = object : MessageActions {
        override fun onTap(m: MessageResponse, anchor: View) {
            if (selectedIds.isNotEmpty()) { setSelection(selectedIds.toggle(m.id)); return }
            if (m.deleted) return
            // #318: присланный фон — предложить применить.
            ru.spiritus.android.core.ChatBackgroundSpec.parseShare(m.body)?.let { spec -> askApplyBackground(spec); return }
            openMessageMenu(m, anchor)
        }
        override fun onLongPress(m: MessageResponse, anchor: View) {
            when {
                selectedIds.isNotEmpty() -> setSelection(selectedIds.toggle(m.id))
                else -> setSelection(setOf(m.id))
            }
        }
        // #155/#324: повторное удержание единственного выбранного — выделение текста под пальцем.
        override fun wantsTextSelection(m: MessageResponse) =
            selectedIds == setOf(m.id) && !m.body.isNullOrBlank() && !m.deleted && !m.isUnsupported &&
                ru.spiritus.android.core.ChatBackgroundSpec.parseShare(m.body) == null
        override fun onTextSelectionStarted(m: MessageResponse) { textSelectId = m.id }
        override fun canQuote(m: MessageResponse) = timeline.chat?.canPost ?: true
        override fun onQuoteFragmentAt(m: MessageResponse, fragment: String, offset: Int?) {
            setSelection(emptySet())
            if (m.senderId == selfId || chat?.type == "SECRET") {
                // Своя цитата (или SECRET): просто «> текст» в поле, без привязки к сообщению.
                if (m.senderId != selfId) replyTo = m
                val q = MessageQuote.build(fragment)
                if (q.isNotEmpty()) input.appendMarkdown(q)
            } else {
                replyTo = m
                replyQuote = fragment.take(MAX_QUOTE_CHARS).trim().takeIf { it.isNotEmpty() }?.let { ReplyQuote(m.id, it, offset) }
            }
            renderComposer(); input.focusAndShowKeyboard()
        }
        override fun onQuoteClick(messageId: String, quoteText: String?, quoteOffset: Int?) =
            jumpTo(messageId, quoteText?.let { it to quoteOffset })
        override fun onCallBack(m: MessageResponse) { // #584
            if (selectedIds.isNotEmpty()) setSelection(selectedIds.toggle(m.id)) else startCall(m.call?.video == true)
        }
        // #327: голос и отметка пункта — ответ сервера сразу в ленту (остальным придёт message.updated).
        override fun onPollVote(m: MessageResponse, optionIds: List<String>) {
            launch { runCatching { vm.api.votePoll(chatId, m.id, optionIds) }.onSuccess { timeline.replace(it) }.onFailure { app.toast(apiErrorText(context, it)) } }
        }
        override fun onPollToggle(m: MessageResponse, optionId: String) {
            launch { runCatching { vm.api.togglePollItem(chatId, m.id, optionId) }.onSuccess { timeline.replace(it) }.onFailure { app.toast(apiErrorText(context, it)) } }
        }
        // #572: адресная карточка-приглашение — после ответа карточку перечитываем (у собеседника — message.updated).
        override fun onInviteAccept(m: MessageResponse, invite: ru.spiritus.android.data.InviteInfo, done: () -> Unit) {
            launch {
                runCatching { vm.api.acceptChatInvite(invite.chatId) }
                    .onSuccess { joined ->
                        refreshInviteCard(m)
                        done()
                        open(Dest.Chat(joined.id))
                    }
                    .onFailure { onInviteError(m, it); done() }
            }
        }
        override fun onInviteDecline(m: MessageResponse, invite: ru.spiritus.android.data.InviteInfo, done: () -> Unit) {
            launch {
                runCatching { vm.api.declineChatInvite(invite.chatId) }
                    .onSuccess { refreshInviteCard(m); done() }
                    .onFailure { onInviteError(m, it); done() }
            }
        }
        // #586: «Написать» — личка с пользователем (создаётся при необходимости).
        override fun onContactWrite(m: MessageResponse, contact: ru.spiritus.android.data.ContactInfo) {
            if (selectedIds.isNotEmpty()) { setSelection(selectedIds.toggle(m.id)); return } // режим выделения
            if (contact.userId == vm.selfUser.value?.id) return
            launch {
                runCatching { vm.api.createChat(ru.spiritus.android.data.CreateChatRequest(type = "DIRECT", participantIds = listOf(contact.userId))) }
                    .onSuccess { open(Dest.Chat(it.id)) }
                    .onFailure { app.toast(apiErrorText(context, it)) }
            }
        }
        override fun onContactAdd(m: MessageResponse, contact: ru.spiritus.android.data.ContactInfo, done: () -> Unit) {
            launch {
                runCatching { vm.api.addContact(contact.userId) }
                    .onSuccess { app.toast(string(R.string.contact_card_added)); refreshInviteCard(m) }
                    .onFailure { app.toast(apiErrorText(context, it)) }
                done()
            }
        }
        // #692: inline-кнопки бота. callback — ждём ответ (сервер до ~10 с, readTimeout клиента 30 с); сеть упала — кнопка снова активна.
        override fun onBotButton(m: MessageResponse, button: ru.spiritus.android.core.BotButton, done: () -> Unit) {
            if (selectedIds.isNotEmpty()) { setSelection(selectedIds.toggle(m.id)); done(); return }
            when (button) {
                is ru.spiritus.android.core.BotButton.Callback -> launch {
                    runCatching { vm.api.botCallback(chatId, m.id, button.data) }
                        .onSuccess { showBotAnswer(it) }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                    done()
                }
                is ru.spiritus.android.core.BotButton.Url -> { openBotUrl(button.url); done() }
                is ru.spiritus.android.core.BotButton.Copy -> {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("bot", button.copy))
                    app.toast(string(R.string.bot_copied)); done()
                }
                is ru.spiritus.android.core.BotButton.SwitchInline -> { onSwitchInline(m, button); done() }
                is ru.spiritus.android.core.BotButton.Inert -> done()
            }
        }
        override fun onDoubleTap(m: MessageResponse) { if (!m.deleted) react(m, ru.spiritus.android.ui.QUICK_REACTIONS.first()) }
        override fun onReplyClick(messageId: String) = jumpTo(messageId)
        override fun onReact(m: MessageResponse, emoji: String) = react(m, emoji)
        override fun onReactionUsers(m: MessageResponse, emoji: String) { showReactionUsers(context, app.overlays, vm, scope, chatId, m, emoji, timeline.chat?.participants.orEmpty()) { open(Dest.UserProfile(it)) } }
        override fun onComments(m: MessageResponse) = open(Dest.Comments(chatId, m.id, m.body))
        override fun onOpenUser(userId: String) = open(Dest.UserProfile(userId))
        override fun onHashtag(tag: String) = open(Dest.SearchInChat(chatId, tag))
        override fun onVoicePlay(attId: String) {}
    }

    /** #692: ответ бота на callback: text — тост, showAlert — диалог, url — открыть (с подтверждением). */
    private fun showBotAnswer(a: ru.spiritus.android.data.CallbackAnswerResponse) {
        val text = a.text?.takeIf { it.isNotBlank() }
        if (text != null) {
            if (a.showAlert) app.overlays.show(ru.spiritus.android.ui.kit.Dialog(context, text, null, buttons = listOf(context.getString(android.R.string.ok) to { true })))
            else app.toast(text)
        }
        a.url?.takeIf { it.isNotBlank() }?.let { openBotUrl(it) }
    }

    /** #692: внешняя ссылка из кнопки бота — только после подтверждения; только http(s). */
    private fun openBotUrl(url: String) {
        val uri = runCatching { android.net.Uri.parse(url) }.getOrNull()
        if (uri?.scheme != "http" && uri?.scheme != "https") return
        app.overlays.confirm(context, string(R.string.bot_open_link_title), url, string(R.string.bot_open_link_open)) {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** #572: перечитать карточку-приглашение после ответа (статус меняет сервер). */
    private suspend fun refreshInviteCard(m: MessageResponse) {
        runCatching { vm.api.message(chatId, m.id) }.onSuccess { timeline.replace(it) }
    }

    private suspend fun onInviteError(m: MessageResponse, e: Throwable) {
        val status = (e as? ru.spiritus.android.data.ApiException)?.status
        app.toast(when (status) {
            404, 409, 410 -> context.getString(R.string.invite_error_gone)
            else -> apiErrorText(context, e)
        })
        refreshInviteCard(m) // карточка может быть уже в итоговом состоянии (отклонено/истекло)
    }

    private fun canReply(m: MessageResponse) = chat?.canPost != false && !m.deleted && voice.state == "idle" && selectedIds.isEmpty()

    private fun setReply(m: MessageResponse?) {
        if (m != null) cancelEditing()
        replyTo = m
        replyQuote = null
        renderComposer()
        if (m != null) input.focusAndShowKeyboard()
    }

    /** #318: применить присланный фон — для этого чата или для всех. */
    private fun askApplyBackground(spec: ru.spiritus.android.core.ChatBackgroundSpec) {
        app.overlays.choose(context, string(R.string.bg_apply_title), listOf(string(R.string.bg_apply_here), string(R.string.bg_apply_all)), -1) { i ->
            launch {
                vm.setBackground(if (i == 0) chatId else null, spec)
                    .onSuccess { app.toast(string(R.string.bg_applied)) }
                    .onFailure { app.toast(apiErrorText(context, it)) }
            }
        }
    }

    /**
     * #366: меню при открытой клавиатуре. Меню само закрывает клавиатуру (#302), лента от этого вырастает и сообщение
     * уезжает, а копия в меню оставалась на старом месте. Теперь сначала клавиатура уезжает и лента перестраивается,
     * потом меню открывается у актуального положения сообщения (вид ищется заново по id).
     * #403: то же для тапа — и с ожиданием конца анимации ленты (см. [LayoutSettle]).
     */
    private fun openMessageMenu(m: MessageResponse, anchor: View) {
        val ime = androidx.core.view.WindowInsetsCompat.Type.ime()
        fun keyboardShown() = androidx.core.view.ViewCompat.getRootWindowInsets(list)?.isVisible(ime) == true
        // #403: ждём не только флага клавиатуры (он гаснет в начале анимации), но и пока лента перестанет расти
        if (!LayoutSettle.needed(keyboardShown(), list.height, fullListHeight, 24.dp)) { showMessageMenu(m, anchor); return }
        if (keyboardShown()) input.hideKeyboard()
        val settle = LayoutSettle()
        fun attempt() {
            if (settle.check(keyboardShown(), list.height, 32)) showMessageMenu(m, messageBubble(m.id) ?: anchor)
            else list.postDelayed({ attempt() }, 32)
        }
        attempt()
    }

    /** Пузырь сообщения на экране (null — не видно). */
    private fun messageBubble(id: String): View? {
        val idx = adapter.currentList.indexOfFirst { it is ChatItem.Msg && it.m.id == id }.takeIf { it >= 0 } ?: return null
        return (lm.findViewByPosition(idx) as? MessageView)?.bubble?.takeIf { it.isAttachedToWindow }
    }

    /** #509: открытое меню сообщения — его выделенная копия обновляется вместе с лентой. */
    private var openMenu: MessageMenu? = null

    private fun showMessageMenu(m: MessageResponse, anchor: View) {
        val c = chat
        val ctx = MessageActionContext(isOwn = m.senderId == selfId, chatType = c?.type, canPost = c?.canPost ?: true,
            pinned = c?.pinnedMessage?.id == m.id, singleAttachment = m.attachments.size == 1,
            canSeeReactors = ru.spiritus.android.ui.canSeeReactors(m, c?.type, c?.role))
        val acts = availableMessageActions(m, ctx)
        val items = ArrayList<MenuItem>()
        for (a in acts) items += when (a) {
            MessageAction.REPLY -> MenuItem(string(R.string.chat_reply), R.drawable.ic_reply) { setReply(m) }
            MessageAction.QUOTE -> MenuItem(string(R.string.chat_quote), R.drawable.ic_quote) {
                val plain = TextStyles.parse(m.body.orEmpty()).plain
                messageActions.onQuoteFragmentAt(m, plain.trim(), plain.indexOf(plain.trim()).takeIf { it >= 0 })
            }
            MessageAction.COPY -> MenuItem(string(R.string.chat_copy), R.drawable.ic_copy) {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("message", TextStyles.strip(m.body ?: "")))
                app.toast(string(R.string.chat_copied))
            }
            MessageAction.EDIT -> MenuItem(string(R.string.common_edit), R.drawable.ic_edit) { startEditing(m) }
            MessageAction.PIN -> MenuItem(string(if (ctx.pinned) R.string.chat_unpin_message else R.string.chat_pin_message), if (ctx.pinned) R.drawable.ic_unpin else R.drawable.ic_pin) {
                launch {
                    runCatching { if (ctx.pinned) vm.api.unpinMessage(chatId) else vm.api.pinMessage(chatId, m.id) }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                    timeline.refreshChatInfo()
                }
            }
            MessageAction.RECEIPTS -> MenuItem(string(R.string.read_receipts_title), R.drawable.ic_eye) { showReadReceipts(context, app.overlays, vm, scope, chatId, m, timeline.chat?.participants.orEmpty()) { open(Dest.UserProfile(it)) } }
            MessageAction.REACTIONS -> MenuItem(string(R.string.reactions_sheet_title), R.drawable.ic_emoji) { showReactionUsers(context, app.overlays, vm, scope, chatId, m, null, timeline.chat?.participants.orEmpty()) { open(Dest.UserProfile(it)) } }
            MessageAction.SAVE_MEDIA -> MenuItem(string(R.string.redesign_save_media), R.drawable.ic_download) {
                launch {
                    var ok = true
                    for (att in m.attachments) ok = saveAttachmentToDevice(context, vm, att, if (timeline.isSecretChat) timeline.secretKey else null) && ok
                    app.toast(string(if (ok) R.string.downloads_saved else R.string.downloads_failed))
                }
            }
            MessageAction.OPEN_MEDIA -> MenuItem(string(R.string.chat_open_file), R.drawable.ic_file) {
                val att = m.attachments.first()
                launch {
                    runCatching {
                        val f = ru.spiritus.android.ui.downloadPossiblyDecrypted(context, vm, att.id, att.fileName.ifBlank { att.id }, if (timeline.isSecretChat) timeline.secretKey else null)
                        ru.spiritus.android.ui.openFile(context, f, att.contentType)
                    }
                }
            }
        }
        if (c?.type != "SECRET" && !m.deleted && m.nonce == null) items.add((items.indexOfFirst { it.icon == R.drawable.ic_pin || it.icon == R.drawable.ic_unpin } + 1).coerceIn(0, items.size),
            MenuItem(string(R.string.chat_forward), R.drawable.ic_forward) { open(Dest.ForwardPicker(chatId, listOf(m.id))) })
        items += MenuItem(string(R.string.redesign_select), R.drawable.ic_check) { setSelection(setOf(m.id)) }
        // #327: отозвать голос; завершить опрос — автор.
        m.poll?.let { poll ->
            if (poll.kind == "POLL" && !poll.closed && poll.options.any { it.chosen }) items += MenuItem(string(R.string.poll_retract), R.drawable.ic_close) {
                launch { runCatching { vm.api.votePoll(chatId, m.id, emptyList()) }.onSuccess { timeline.replace(it) }.onFailure { app.toast(apiErrorText(context, it)) } }
            }
            if (!poll.closed && m.senderId == selfId) items += MenuItem(string(if (poll.kind == "CHECKLIST") R.string.poll_close_list else R.string.poll_close), R.drawable.ic_check) {
                launch { runCatching { vm.api.closePoll(chatId, m.id) }.onSuccess { timeline.replace(it) }.onFailure { app.toast(apiErrorText(context, it)) } }
            }
        }
        if (canDelete(m)) items += MenuItem(string(R.string.common_delete), R.drawable.ic_trash, danger = true) {
            app.overlays.confirm(context, string(R.string.common_delete), string(R.string.chat_delete_confirm), string(R.string.common_delete), danger = true) {
                launch { runCatching { vm.api.deleteMessage(chatId, m.id) }.onSuccess { timeline.replace(it) }.onFailure { app.toast(apiErrorText(context, it)) } }
            }
        }
        val menu = MessageMenu(context, anchor, ru.spiritus.android.ui.quickReactions(reactionSet, reactionRecents), m.myReaction, canReact = true, items = items,
            liveAnchor = { messageBubble(m.id) }) { e -> react(m, e) }
        openMenu = menu
        menu.onDismiss = { if (openMenu === menu) openMenu = null }
        app.overlays.show(menu)
    }

    /** Реакция (#9): тот же эмодзи — снять, другой — поставить; оптимистично с откатом. */
    private fun react(m: MessageResponse, emoji: String) {
        val target = m.reactionAfterPick(emoji)
        val before = timeline.messages.firstOrNull { it.id == m.id } ?: return
        timeline.replace(before.withMyReaction(target))
        launch {
            try {
                timeline.replace(if (target == null) vm.api.removeReaction(chatId, m.id) else vm.api.setReaction(chatId, m.id, target))
            } catch (e: Exception) {
                timeline.replace(before)
                app.toast(apiErrorText(context, e))
                return@launch
            }
            if (target != null) runCatching { vm.settings.pushReactionRecent(target) }
        }
    }

    private fun openImage(att: ru.spiritus.android.data.AttachmentResponse) {
        val images = timeline.displayMessages.flatMap { m -> m.attachments.filter { it.isImage && !it.isSticker } }
        showMediaViewer(images, att, if (timeline.isSecretChat) timeline.secretKey else null)
    }

    private fun openStickerPack(packId: String) {
        ru.spiritus.android.ui.stickers.showStickerPackSheet(context, app.overlays, vm, scope, packId,
            if (timeline.isSecretChat) null else { id -> sendSticker(id) }) { open(Dest.StickerPack(packId)) }
    }

    // ---------- Меню чата ----------

    private fun openHeader() {
        val c = chat ?: return
        when (c.type) {
            "DIRECT", "SECRET" -> c.otherParticipant(selfId)?.let { open(Dest.UserProfile(it.userId)) }
            "GROUP", "CHANNEL" -> open(Dest.ChatInfo(chatId))
        }
    }

    /** Нижний лист «⋮» (макет §2.2 B): профиль, закрепить, уведомления, очистить, удалить/покинуть. */
    private fun showChatMenu() {
        val c = chat ?: return
        val peer = if (c.type == "DIRECT") c.otherParticipant(selfId)?.userId else null
        if (peer == null) { buildChatMenu(c, null, false); return }
        launch {
            // Кэш — сразу (меню не ждёт сеть); свежие данные подтягиваем в фоне для следующего открытия.
            val cached = vm.repo.cachedUser(peer)
            if (cached != null) {
                buildChatMenu(c, peer, cached.inContacts)
                runCatching { vm.repo.refreshUser(peer) }
            } else {
                val u = runCatching { vm.repo.refreshUser(peer) }.getOrNull()
                buildChatMenu(c, peer, u?.inContacts == true)
            }
        }
    }

    /** #466: добавить собеседника в контакты и сразу предложить имя «для себя»; или удалить из контактов. */
    private fun toggleContact(peer: String, inContacts: Boolean) {
        launch {
            if (inContacts) {
                runCatching { vm.api.removeContact(peer) }.onFailure { app.toast(apiErrorText(context, it)) }
            } else {
                val ok = runCatching { vm.api.addContact(peer) }.onFailure { app.toast(apiErrorText(context, it)) }.isSuccess
                if (ok) {
                    val cur = runCatching { vm.repo.refreshUser(peer) }.getOrNull() ?: vm.repo.cachedUser(peer)
                    app.overlays.prompt(context, string(R.string.contact_rename), cur?.displayName.orEmpty(), confirm = string(R.string.common_save)) { name ->
                        launch { runCatching { vm.api.setContactName(peer, name) }.onFailure { app.toast(apiErrorText(context, it)) }; runCatching { vm.repo.refreshUser(peer) } }
                        true
                    }
                }
            }
            runCatching { vm.repo.refreshUser(peer) }
        }
    }

    private fun buildChatMenu(c: ru.spiritus.android.data.ChatResponse, peer: String?, inContacts: Boolean) {
        val items = ArrayList<MenuItem>()
        if (c.type != "SELF") items += MenuItem(string(if (c.type == "DIRECT" || c.type == "SECRET") R.string.redesign_profile else R.string.chat_info), R.drawable.ic_person) { openHeader() }
        if (peer != null) items += MenuItem(string(if (inContacts) R.string.contacts_remove else R.string.contacts_add), R.drawable.ic_person) { toggleContact(peer, inContacts) }
        if (c.type == "SECRET") items += MenuItem(string(R.string.secret_verify_title), R.drawable.ic_lock) { open(Dest.SecretKeyVerify(chatId)) }
        items += MenuItem(string(if (c.isPinned) R.string.chat_unpin else R.string.chat_pin), if (c.isPinned) R.drawable.ic_unpin else R.drawable.ic_pin) {
            launch {
                runCatching { if (c.isPinned) vm.api.unpinChat(chatId) else vm.api.pinChat(chatId) }
                    .onSuccess { timeline.chat = it }.onFailure { app.toast(apiErrorText(context, it)) }
            }
        }
        // #318: свой фон чата.
        items += MenuItem(string(R.string.bg_title_chat), R.drawable.ic_image) { open(Dest.ChatBackground(chatId)) }
        // #405: фон для всех участников — владелец и администраторы канала или группы
        if ((c.type == "CHANNEL" || c.type == "GROUP") && (c.role == "OWNER" || c.role == "ADMIN"))
            items += MenuItem(string(R.string.bg_title_for_all), R.drawable.ic_image) { open(Dest.ChatBackground(chatId, forAll = true)) }
        items += MenuItem(string(R.string.chat_notifications), if (c.isMuted()) R.drawable.ic_bell else R.drawable.ic_bell_off) {
            showChatNotifications(context, app.overlays, c) { muted, until, preview, sound, vibrate ->
                launch {
                    runCatching { vm.api.updateNotificationSettings(chatId, muted, until, preview, sound, vibrate) }
                        .onSuccess { timeline.chat = it }.onFailure { app.toast(apiErrorText(context, it)) }
                }
            }
        }
        items += MenuItem(string(R.string.chat_clear_history), R.drawable.ic_clear_history) {
            app.overlays.confirm(context, string(R.string.chat_clear_history), string(R.string.chat_clear_history_confirm), string(R.string.common_delete), danger = true) {
                launch {
                    runCatching { vm.api.clearHistory(chatId) }.onSuccess { timeline.resetForReload(); timeline.loadInitial() }.onFailure { app.toast(apiErrorText(context, it)) }
                }
            }
        }
        if (c.type == "GROUP" || c.type == "CHANNEL") {
            if (c.role == "OWNER") items += MenuItem(string(R.string.chat_delete_chat), R.drawable.ic_trash, danger = true) {
                app.overlays.confirm(context, string(R.string.chat_delete_chat), string(R.string.chat_delete_chat_confirm), string(R.string.common_delete), danger = true) {
                    launch { runCatching { vm.api.deleteChat(chatId) }.onSuccess { vm.repo.forgetChat(chatId); close() }.onFailure { app.toast(apiErrorText(context, it)) } }
                }
            } else items += MenuItem(string(if (c.type == "CHANNEL") R.string.chat_leave_channel else R.string.chat_leave_group), R.drawable.ic_logout, danger = true) {
                app.overlays.confirm(context, string(if (c.type == "CHANNEL") R.string.chat_leave_channel else R.string.chat_leave_group),
                    string(R.string.chat_leave_confirm), string(R.string.chat_leave_action), danger = true) {
                    launch { runCatching { vm.api.leaveChat(chatId) }.onSuccess { vm.repo.forgetChat(chatId); close() }.onFailure { app.toast(apiErrorText(context, it)) } }
                }
            }
        }
        app.overlays.show(Sheet(context, null, items))
    }

    private fun unpinMessage() = launch {
        runCatching { vm.api.unpinMessage(chatId) }.onFailure { app.toast(apiErrorText(context, it)) }
        timeline.refreshChatInfo()
    }

    // ---------- Отправка ----------

    private fun applyOutcome(o: SendOutcome) {
        when (o) {
            is SendOutcome.Sent -> { timeline.append(o.message); replyTo = null; renderComposer(); timeline.markReadUpTo(o.message.createdAt) }
            SendOutcome.Queued -> { replyTo = null; renderComposer(); app.toast(string(R.string.offline_queued)) }
            is SendOutcome.Failed -> app.toast(apiErrorText(context, o.error))
        }
    }

    private suspend fun sendNow(body: String, uris: List<Uri>, compress: Boolean = true, asFiles: Boolean = false): Boolean {
        val secret = chat?.type == "SECRET"
        val key = timeline.secretKey
        if (secret && key == null) { app.toast(string(R.string.secret_wait_peer)); return false }
        val o = vm.repo.enqueue(SendSpec(
            chatId = chatId, body = body.ifEmpty { null },
            attachments = uris.map { PendingAttachment(uri = it.toString(), fileName = "", contentType = "") },
            replyToMessageId = replyTo?.id, quoteText = activeQuote()?.text, quoteOffset = activeQuote()?.offset,
            secretKey = if (secret) key else null, compress = compress, asFiles = asFiles, topicId = sendTopicId,
        ))
        applyOutcome(o)
        return o !is SendOutcome.Failed
    }

    private fun sendText() {
        if (!textSending) autoReplaceOnSend() // #461
        val body = input.markdown().trim()
        if (body.isEmpty() || textSending) return
        // #261: поле очищаем сразу — строка уже в очереди (её видно в ленте со статусом).
        input.clear()
        textSending = true
        renderComposer()
        launch {
            try {
                for (part in splitMessage(body).ifEmpty { listOf("") }) if (!sendNow(part, emptyList())) break
            } finally {
                textSending = false
                renderComposer()
            }
        }
    }

    private fun sendSticker(stickerId: String) = launch {
        if (blockedByRestriction(RestrictionKind.OTHER)) return@launch
        applyOutcome(vm.repo.enqueue(SendSpec(chatId = chatId, stickerId = stickerId, replyToMessageId = replyTo?.id, topicId = sendTopicId)))
    }

    private suspend fun enqueueMedia(f: File, mime: String, kind: String, dur: Int, waveform: String?): Boolean {
        val o = vm.repo.enqueue(SendSpec(
            chatId = chatId,
            attachments = listOf(PendingAttachment(uri = f.absolutePath, fileName = f.name, contentType = mime, kind = kind, durationSec = dur, waveform = waveform)),
            replyToMessageId = replyTo?.id,
            secretKey = if (chat?.type == "SECRET") timeline.secretKey else null,
            compress = false, topicId = sendTopicId,
        ))
        applyOutcome(o)
        return o !is SendOutcome.Failed
    }

    private fun outboxBody(row: OutboxEntry): String? {
        val body = row.body ?: return null
        if (row.nonce == null) return TextStyles.strip(body)
        val key = timeline.secretKey ?: return body
        return SecretCrypto.decryptText(key, row.nonce, body) ?: body
    }

    private val outboxActions = object : OutboxActions {
        override fun retry(id: String) { launch { applyOutcome(vm.repo.retryEntry(id)) } }
        override fun delete(id: String) { cancelledRows += id; launch { vm.repo.deleteEntry(id) } }
        override fun askCancel(id: String) {
            app.overlays.confirm(context, string(R.string.chat_cancel_sending), null, string(R.string.common_cancel_sending_yes), danger = true) {
                cancelledRows += id
                launch { vm.repo.deleteEntry(id) }
            }
        }
    }

    private fun playNextVoice(finished: String) {
        val order = timeline.displayMessages.flatMap { m -> m.attachments.filter { it.isAudio }.map { it } }
        val idx = order.indexOfFirst { it.id == finished }
        // #42: дальше — только следующее непрослушанное; последнее не включает автозапуск.
        val next = order.getOrNull(idx + 1)?.takeIf { !ru.spiritus.android.ui.VoicePlayedStore.isPlayed(context, it.id) } ?: return
        VoicePlayer.play(context, vm, next, if (timeline.isSecretChat) timeline.secretKey else null)
    }

    // ---------- Вложения ----------

    /** #752: true и тост с причиной, если мне запрещена отправка такого вида. */
    private fun blockedByRestriction(kind: RestrictionKind): Boolean {
        val r = chat?.myRestrictions(selfId) ?: return false
        if (!restrictionBlocks(r, kind)) return false
        app.toast(restrictionText(context, kind, r))
        return true
    }

    private fun openAttach() {
        if (blockedByRestriction(RestrictionKind.MEDIA)) return
        setPanel(false)
        input.hideKeyboard()
        app.overlays.show(AttachSheet(context, scope, object : AttachActions {
            override fun camera() = takePhoto()
            override fun systemPicker() {
                app.launch(ActivityResultContracts.PickMultipleVisualMedia(10), PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) { uris ->
                    if (uris.isNotEmpty()) openPreview(uris, previewCaptionFromInput(input.markdown()))
                }
            }
            override fun files() {
                app.launch(ActivityResultContracts.OpenMultipleDocuments(), arrayOf("*/*")) { uris ->
                    if (uris.isNotEmpty()) openPreview(uris, previewCaptionFromInput(input.markdown()))
                }
            }
            // #329: музыка — аудиофайлы, сервер помечает их AUDIO (карточка трека в ленте)
            override fun music() {
                app.launch(ActivityResultContracts.OpenMultipleDocuments(), arrayOf("audio/*")) { uris ->
                    if (uris.isNotEmpty()) openPreview(uris, previewCaptionFromInput(input.markdown()))
                }
            }
            override fun confirm(uris: List<Uri>) = openPreview(uris, previewCaptionFromInput(input.markdown()))
            override fun requestMedia(onDone: () -> Unit) =
                app.requestPermissions(AppPermissions.media(), R.string.perm_media_denied, { AppPermissions.hasAnyMedia(context) }) { onDone() }
            // #327: опросы — не в секретных чатах (текст шифруется).
            override val poll: (() -> Unit)? get() = if (timeline.isSecretChat) null else ({ open(Dest.CreatePoll(chatId)) })
        }))
    }

    private fun takePhoto() {
        app.requestPermissions(arrayOf(Manifest.permission.CAMERA), R.string.perm_camera_denied, { AppPermissions.has(context, Manifest.permission.CAMERA) }) { ok ->
            if (!ok) return@requestPermissions
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(dir, "photo_${System.currentTimeMillis()}.jpg"))
            app.launch(ActivityResultContracts.TakePicture(), uri) { done -> if (done) openPreview(listOf(uri), previewCaptionFromInput(input.markdown())) }
        }
    }

    private fun openPreview(uris: List<Uri>, caption: String) {
        app.overlays.show(AttachPreview(context, scope, uris, caption,
            onEditPhoto = { u, mode, done -> app.overlays.show(PhotoEditor(context, scope, u, mode, done)) },
        ) { req ->
            sending = true
            if (req.caption.isNotEmpty()) input.clear()
            launch {
                try { sendNow(req.caption, req.uris, req.compress, req.asFiles) } finally { sending = false }
            }
        })
    }

    /** Медиа из клавиатуры/буфера (#168): одиночный стикер — в пак «Из клавиатуры», иначе — окно отправки. */
    private fun onMediaReceived(received: List<Uri>) {
        val serverId = vm.api.server?.id
        val uid = selfId
        if (received.size == 1 && !timeline.isSecretChat && serverId != null && uid != null) {
            val uri = received.first()
            launch {
                val bytes = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
                val stickerId = if (bytes != null && ru.spiritus.android.core.KeyboardStickers.looksLikeSticker(bytes)) {
                    val mime = context.contentResolver.getType(uri) ?: "image/webp"
                    runCatching { ru.spiritus.android.data.KeyboardStickerImporter(context, vm.api, serverId, uid).import(bytes, mime, string(R.string.keyboard_sticker_pack)) }.getOrNull()
                } else null
                if (stickerId != null) sendSticker(stickerId) else openCopied(received)
            }
        } else openCopied(received)
    }

    private fun openCopied(received: List<Uri>) {
        val copied = received.mapNotNull { MediaCompress.copyToCache(context, it) }
        if (copied.isEmpty()) { app.toast(string(R.string.attach_paste_failed)); return }
        openPreview(copied, previewCaptionFromInput(input.markdown()))
    }

    // ---------- Панель эмодзи/стикеров ----------

    // ---------- Панель эмодзи ⇄ клавиатура (#257) ----------

    /** Панель уже «закрыта», но держит место, пока выезжает клавиатура. */
    private var closingPanel = false
    private var closeFallback: kotlinx.coroutines.Job? = null

    /** Панель → клавиатура без рывка: клавиатура выезжает поверх места панели, затем панель убирается. */
    private fun closePanelForKeyboard() {
        if (!panelOpen) return
        panelOpen = false
        closingPanel = true
        composer.setPanelOpen(false)
        renderBotKeyboardButton()
        renderMentions()
        closeFallback?.cancel()
        // Клавиатура так и не появилась (внешняя, отказ IME) — убираем панель сами.
        closeFallback = launch { kotlinx.coroutines.delay(700); if (closingPanel) finishPanelClose() }
    }

    private fun finishPanelClose() {
        closingPanel = false
        closeFallback?.cancel()
        panel.visible = false
        column.reapplyInsets()
    }

    private fun setPanel(open: Boolean, mode: PanelMode = PanelMode.EMOJI) {
        closingPanel = false
        closeFallback?.cancel()
        panelOpen = open
        if (open) panelMode = mode
        val bot = open && mode == PanelMode.BOT
        composer.setPanelOpen(open && !bot)
        renderBotKeyboardButton()
        if (bot) {
            val kb = (botReply?.markup as? ReplyKeyboard)
            val bv = botKeyboardView ?: BotKeyboardView(context).also {
                it.onPress = { label -> pressBotKey(label) }
                botKeyboardView = it
                panel.addView(it, FrameLayout.LayoutParams(MATCH, MATCH))
            }
            if (kb != null) bv.bind(kb.rows, kb.resize)
            bv.visible = true
            messagePanel?.visible = false
            val ime = root.imeHeight()
            val full = if (ime > 0) ime - (root.rootWindowInsets?.stableInsetBottom ?: 0) else (panel.layoutParams as LinearLayout.LayoutParams).height
            // resize_keyboard — по содержимому (ряд 48dp), иначе высота системной клавиатуры.
            val lp = panel.layoutParams as LinearLayout.LayoutParams
            lp.height = if (kb != null && kb.resize) (kb.rows.size * 54 + 6).dp.coerceAtMost(maxOf(full, 280.dp)) else maxOf(full, 280.dp)
            panel.layoutParams = lp
            panel.visible = true
            column.reapplyInsets()
            renderMentions()
            return
        }
        botKeyboardView?.visible = false
        if (open && messagePanel == null) {
            messagePanel = MessagePanel(context, vm, scope, app.overlays, object : PanelActions {
                override fun emoji(e: String) = input.edit { val at = selectionMin; replace(selectionMin, selectionMax, e); placeCursorBeforeCharAt(at + e.length) }
                override fun sticker(packId: String, stickerId: String) { sendSticker(stickerId) }
            override fun customEmoji(packId: String, stickerId: String, emoji: String) = input.insertCustomEmoji(emoji, packId, stickerId) // #319
                override fun openPack(packId: String) = open(Dest.StickerPack(packId))
                override fun openEmojis() = open(Dest.Emojis)
                override fun pickGif(onPicked: (Uri) -> Unit) = app.launch(ActivityResultContracts.GetContent(), "image/gif") { u -> u?.let(onPicked) }
                override fun toast(text: CharSequence) = app.toast(text)
            })
            panel.addView(messagePanel, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        messagePanel?.visible = true
        val kb = root.imeHeight()
        if (open) {
            val lp = panel.layoutParams as LinearLayout.LayoutParams
            // Без IME (бот → эмодзи) держим прежнюю высоту панели, чтобы не прыгало.
            val base = if (kb > 0) kb - (root.rootWindowInsets?.stableInsetBottom ?: 0) else lp.height
            lp.height = maxOf(base, 280.dp)
            panel.layoutParams = lp
        }
        panel.visible = open
        // Клавиатура → панель: панель встаёт сразу высотой клавиатуры, а та уезжает под неё.
        column.reapplyInsets()
        renderMentions()
    }

    // ---------- Запись ----------

    private val composerActions = object : ComposerActions {
        override fun onTogglePanel() {
            if (panelOpen && panelMode == PanelMode.EMOJI) { closePanelForKeyboard(); input.focusAndShowKeyboard() }
            else { input.hideKeyboard(); setPanel(true) }
        }
        override fun onBotKeyboard() {
            if (panelOpen && panelMode == PanelMode.BOT) { closePanelForKeyboard(); input.focusAndShowKeyboard() }
            else { input.hideKeyboard(); setPanel(true, PanelMode.BOT) }
        }
        override fun onAttach() = openAttach()
        override fun onCommands() {
            if (input.text.isEmpty()) input.setPlain("/")
            input.focusAndShowKeyboard()
            renderCommands()
        }
        override fun onSend() { if (editing != null) saveEditing() else sendText() }
        override fun onSendLater() {
            if (editing != null || timeline.isSecretChat || chat?.type == "SECRET" || textSending) return
            val body = input.markdown().trim()
            scheduled.scheduleNew(body, replyTo?.id, sendTopicId) { input.clear(); replyTo = null; renderComposer() }
        }
        override fun onCancelReply() { if (editing != null) cancelEditing() else setReply(null) }
        // #288: тап по плашке — к сообщению (правка или ответ), как переход по цитате.
        override fun onReplyClick() { (editing ?: replyTo)?.let { jumpTo(it.id) } }
        override fun onRecordZones(cancelled: Boolean, locked: Boolean) {
            holdCancelled = cancelled; holdLocked = locked
            renderComposer(); renderVideo()
        }
        override fun onVoiceAskDiscard() {
            app.overlays.confirm(context, string(R.string.chat_cancel_voice), string(R.string.record_delete_confirm), string(R.string.common_delete), danger = true) { voice.discard() }
        }

        override fun onRecordStart(mode: String): Boolean {
            if (blockedByRestriction(RestrictionKind.MEDIA)) return false
            if (mode == "voice") {
                if (!AppPermissions.has(context, Manifest.permission.RECORD_AUDIO)) {
                    lastStartAskedPermission = true
                    app.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), R.string.perm_mic_denied, { AppPermissions.has(context, Manifest.permission.RECORD_AUDIO) }) { ok ->
                        if (ok) app.toast(string(R.string.record_hold_voice_hint))
                    }
                    return false
                }
                lastStartAskedPermission = false
                VoicePlayer.stop()
                if (panelOpen && panelMode == PanelMode.BOT) setPanel(false) // #708: при записи клавиатуру бота прячем
                return voice.start()
            }
            // Кружок со звуком: нужны и камера, и микрофон (иначе запись молча получается без звука).
            val videoGranted = { AppPermissions.has(context, Manifest.permission.CAMERA) && AppPermissions.has(context, Manifest.permission.RECORD_AUDIO) }
            if (!videoGranted()) {
                lastStartAskedPermission = true
                app.requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), R.string.perm_video_denied, videoGranted) { ok ->
                    video.cameraGranted = AppPermissions.has(context, Manifest.permission.CAMERA)
                    if (ok) app.toast(string(R.string.record_hold_video_hint))
                }
                return false
            }
            lastStartAskedPermission = false
            video.cameraGranted = true // выдано могли вне этого запроса (настройки, фото, профиль)
            setPanel(false)
            input.hideKeyboard()
            VoicePlayer.stop()
            return video.startHold()
        }

        override fun onRecordEnd(mode: String, started: Boolean, cancelled: Boolean, locked: Boolean, heldMs: Long) {
            if (mode == "voice") { if (started) voiceHoldEnd(cancelled, locked, heldMs) }
            else if (started) videoHoldEnd(cancelled, locked, heldMs)
            else if (heldMs < 250 && !lastStartAskedPermission) { vm.setRecordMode("voice"); app.toast(string(R.string.record_hold_voice_hint)) }
        }
    }

    private fun voiceHoldEnd(cancelled: Boolean, locked: Boolean, heldMs: Long) {
        if (voice.state != "holding" && voice.state != "locked") return
        if (heldMs < 250 && voice.sec < 1) {
            // Короткий тап по кнопке записи — смена голос ⇄ кружок (spec 11.1).
            voice.discard()
            val next = if (recordMode == "voice") "video" else "voice"
            vm.setRecordMode(next)
            app.toast(string(if (next == "voice") R.string.record_hold_voice_hint else R.string.record_hold_video_hint))
            return
        }
        when {
            cancelled -> voice.discard()
            voice.state == "holding" && locked -> voice.state = "locked"
            voice.state == "holding" -> if (voice.sec >= 1) voice.finishSend() else { app.toast(string(R.string.record_too_short)); voice.discard() }
        }
    }

    private fun videoHoldEnd(cancelled: Boolean, locked: Boolean, heldMs: Long) {
        if (video.state != "holding" && video.state != "locked") return
        if (heldMs < 250 && video.sec < 1) { video.discard(); vm.setRecordMode("voice"); app.toast(string(R.string.record_hold_voice_hint)); return }
        when {
            cancelled -> video.discard()
            video.state == "holding" && locked -> video.state = "locked"
            video.state == "holding" -> if (video.sec >= 1) video.finishSend() else { app.toast(string(R.string.record_too_short)); video.discard() }
        }
    }

}

/** #259: сколько держим ушедшую на сервер строку очереди, ожидая сообщение в ленте. */
private const val SENT_ROW_HOLD_MS = 2000L
