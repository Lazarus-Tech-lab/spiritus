package ru.spiritus.android.ui.chat

import ru.spiritus.android.ui.widgets.setNameBadge
import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.core.QUOTE_COLLAPSE_LINES
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReplyPreview
import ru.spiritus.android.ui.formatTimeOfDay
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.typefaceFor
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.avatarColor

/** Подпись цитаты: первая строка текста, а без текста — вид вложения. */
fun replySnippet(context: Context, reply: ReplyPreview): String {
    if (reply.deleted) return context.getString(R.string.reply_deleted)
    val text = ru.spiritus.android.ui.CustomEmoji.fallback(TextStyles.preview(reply.body?.lineSequence()?.firstOrNull()?.trim().orEmpty())) // #319, #368
    if (text.isNotEmpty()) return text
    return context.getString(when (reply.kind) {
        "IMAGE" -> R.string.reply_kind_photo
        "VIDEO" -> R.string.reply_kind_video
        "VOICE" -> R.string.reply_kind_voice
        "VIDEO_MESSAGE" -> R.string.reply_kind_video_note
        "AUDIO" -> R.string.reply_kind_audio
        "STICKER" -> R.string.reply_kind_sticker
        "DOCUMENT" -> R.string.reply_kind_file
        else -> R.string.reply_kind_message
    })
}

fun replyAuthor(context: Context, reply: ReplyPreview, chat: ChatResponse?, selfId: String?): String =
    if (reply.senderId == selfId) context.getString(R.string.reply_you)
    else reply.senderDisplayName ?: chat?.participants?.firstOrNull { it.userId == reply.senderId }?.displayName ?: ""

/** Действия строки сообщения — их обрабатывает экран чата. */
interface MessageActions {
    fun onTap(m: MessageResponse, anchor: View)
    fun onLongPress(m: MessageResponse, anchor: View)
    fun onDoubleTap(m: MessageResponse)
    fun onReplyClick(messageId: String)
    fun onReact(m: MessageResponse, emoji: String)
    fun onReactionUsers(m: MessageResponse, emoji: String)
    fun onComments(m: MessageResponse)
    fun onOpenUser(userId: String)
    fun onHashtag(tag: String)
    fun onVoicePlay(attId: String)
    /** #327: голос в опросе и отметка пункта списка. */
    fun onPollVote(m: MessageResponse, optionIds: List<String>) {}
    /** #584: тап по карточке звонка — перезвон. */
    fun onCallBack(m: MessageResponse) {}
    /** #572: «Подписаться/Вступить» и «Отклонить» на карточке-приглашении. */
    fun onInviteAccept(m: MessageResponse, invite: ru.spiritus.android.data.InviteInfo, done: () -> Unit) = done()
    fun onInviteDecline(m: MessageResponse, invite: ru.spiritus.android.data.InviteInfo, done: () -> Unit) = done()
    /** #586: карточка контакта — «Написать»/тап по карточке, «Добавить в контакты», тап по аватару. */
    fun onContactWrite(m: MessageResponse, contact: ru.spiritus.android.data.ContactInfo) {}
    fun onContactAdd(m: MessageResponse, contact: ru.spiritus.android.data.ContactInfo, done: () -> Unit) = done()
    /** #692: нажатие inline-кнопки бота; [done] — запрос завершён (снять индикатор). */
    fun onBotButton(m: MessageResponse, button: ru.spiritus.android.core.BotButton, done: () -> Unit) = done()
    fun onPollToggle(m: MessageResponse, optionId: String) {}
    /** #324: повторное удержание выделяет текст (а не меняет выбор) — например, единственное выбранное сообщение. */
    fun wantsTextSelection(m: MessageResponse): Boolean = false
    /** #324: выделение текста началось — экран держит текст выделяемым при перепривязке. */
    fun onTextSelectionStarted(m: MessageResponse) {}
    /** #324: есть ли в меню выделения «Цитировать». */
    fun canQuote(m: MessageResponse): Boolean = false
    /** #324: «Цитировать» выделенный фрагмент — ответ + цитата в поле ввода. */
    fun onQuoteFragment(m: MessageResponse, fragment: String) {}
    /** #160: то же, но со смещением фрагмента в полном plain-тексте сообщения. */
    fun onQuoteFragmentAt(m: MessageResponse, fragment: String, offset: Int?) = onQuoteFragment(m, fragment)
    /** #160: нажатие на цитату фрагмента — к оригиналу с подсветкой. */
    fun onQuoteClick(messageId: String, quoteText: String?, quoteOffset: Int?) = onReplyClick(messageId)
}

/** Что нужно строке из состояния экрана. */
class MessageBindState(
    val chat: ChatResponse?,
    val selfId: String?,
    val highlighted: Boolean,
    val selected: Boolean,
    val selectionMode: Boolean,
    val textSelectable: Boolean,
    /** Ширина ленты, px: пузырь — до 78% (макет), пост канала — до 480 dp. */
    val listWidth: Int,
    val hashtags: Boolean,
    /** #160: часть сообщения, которую подсвечиваем при переходе по цитате (null — весь пузырь). */
    val quoteText: String? = null,
    val quoteOffset: Int? = null,
)

/**
 * Строка сообщения (#253, макет §2.2): пузырь входящих слева (белый, хвост внизу слева), своих справа
 * (фирменный цвет, хвост внизу справа), время в конце последней строки. Пост канала — карточка
 * с кнопкой «N комментариев» (§2.4). Стикер и кружок — без пузыря.
 */
@SuppressLint("ViewConstructor")
class MessageView(context: Context, private val env: BubbleEnv, private val actions: MessageActions) : FrameLayout(context) {
    private val outer = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    /** Пост канала: аватар канала и угловая линия иерархии вниз к «Комментариям» (#261). */
    private val avatarCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val channelAvatar = ru.spiritus.android.ui.widgets.AvatarView(context, 34.dp)
    private val treeLine = TreeLineView(context)
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val bubble = BubbleColumn(context).apply { orientation = LinearLayout.VERTICAL }
    private val forwarded: TextView = context.textView(null, Type.CaptionBold)
    private val sender: TextView = context.textView(null, Type.Tab)
    /** #692: «via @bot» под именем отправителя. */
    private val via: TextView = context.textView(null, Type.Caption)
    /** #692: inline-кнопки бота под текстом. */
    private val botButtons = BotButtonsView(context).apply {
        onPress = { b, done -> msg?.let { actions.onBotButton(it, b, done) } ?: done() }
    }
    private val reply = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val replyStripe = View(context)
    private val replyAuthor: TextView = context.textView(null, Type.CaptionBold).apply { singleLine() }
    private val replyText: TextView = context.textView(null, Type.Preview).apply { singleLine() }
    private val sticker = StickerView(context, env)
    private val video = VideoView(context, env)
    private val grid = ImageGridView(context, env)
    private val attachments = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val text = BubbleTextLayout(context)
    /** #327: опрос / список задач. */
    private val pollView = PollView(context).apply {
        onVote = { m, ids -> actions.onPollVote(m, ids) }
        onToggle = { m, id -> actions.onPollToggle(m, id) }
    }
    /** #584: карточка итога звонка (вместо текста). */
    internal val callCard = CallCardView(context)
    /** #572: карточка-приглашение в группу/канал (вместо текста). */
    internal val inviteCard = InviteCardView(context).apply {
        onAccept = { i, done -> msg?.let { actions.onInviteAccept(it, i, done) } ?: done() }
        onDecline = { i, done -> msg?.let { actions.onInviteDecline(it, i, done) } ?: done() }
    }
    /** #586: карточка контакта (вместо текста). */
    internal val contactCard = ContactCardView(context).apply {
        onWrite = { c -> msg?.let { actions.onContactWrite(it, c) } }
        onAdd = { c, done -> msg?.let { actions.onContactAdd(it, c, done) } ?: done() }
        onAvatar = { c -> actions.onOpenUser(c.userId) }
    }
    private val linkPreview = LinkPreviewView(context, env)
    private val meta: TextView = context.textView(null, Type.Time)
    private val reactions = FlowLayout(context, 6.dp)
    /** #408: капсулы реакций внутри пузыря, под текстом (снаружи — только у стикеров и кружков). */
    private val reactionsIn = FlowLayout(context, 6.dp)
    /** #508: у сообщения с превью ссылки реакции и время идут под карточкой (как в Telegram). */
    private val reactionsAfter = FlowLayout(context, 6.dp)
    private val previewFooter = BubbleTextLayout(context).apply { body.visibility = View.GONE }
    private var metaInFooter = false
    private val comments = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val commentsLabel: TextView = context.textView(null, Type.Tab)
    private val commentsIcon = ImageView(context)
    private val commentsArrow = ImageView(context)
    private val bareMeta: TextView = context.textView(null, Type.Time)

    private var msg: MessageResponse? = null
    /** #160: id сообщений, у которых развёрнута длинная цитата над пузырём. */
    private val expandedQuoteHeads = HashSet<String>()

    /** Удержание сообщения — меню и выделение (#286: и с медиа, цитаты, имени отправителя). */
    /** Удержание; [rawX]/[rawY] — точка на экране (NaN — не по тексту: цитата, имя, медиа). */
    fun longPress(rawX: Float = Float.NaN, rawY: Float = Float.NaN) {
        val m = msg ?: return
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        // #324: повторное удержание выбранного сообщения — сразу выделение текста под пальцем.
        if (actions.wantsTextSelection(m) && startTextSelection(m, rawX, rawY)) return
        actions.onLongPress(m, bubble)
    }

    /**
     * #324: включить выделение текста и выделить слово под пальцем (с ручками и меню). Касание, которое
     * держит палец, принадлежит пузырю, поэтому TextView получает синтетическое «нажатие» в этой точке
     * и performLongClick — так система сама выделяет слово. Не по тексту — выделяется весь текст.
     */
    private fun startTextSelection(m: MessageResponse, rawX: Float, rawY: Float): Boolean {
        val tv = text.body
        if (text.visibility != View.VISIBLE || tv.text.isNullOrEmpty() || tv.width == 0) return false
        tv.setTextIsSelectable(true)
        installQuoteMenu(m)
        actions.onTextSelectionStarted(m)
        val loc = IntArray(2).also { tv.getLocationOnScreen(it) }
        val x = rawX - loc[0]; val y = rawY - loc[1]
        val onText = !rawX.isNaN() && x >= 0 && y >= 0 && x <= tv.width && y <= tv.height
        if (onText) {
            val t = android.os.SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
            tv.onTouchEvent(down)
            tv.performLongClick()
            val up = MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
            tv.onTouchEvent(up)
            down.recycle(); up.recycle()
        } else {
            (tv.text as? android.text.Spannable)?.let { android.text.Selection.setSelection(it, 0, it.length) }
            tv.performLongClick()
        }
        return true
    }

    /** #324: «Цитировать» в системном меню выделения. */
    private fun installQuoteMenu(m: MessageResponse) {
        val tv = text.body
        if (!actions.canQuote(m)) { tv.customSelectionActionModeCallback = null; return }
        tv.customSelectionActionModeCallback = object : android.view.ActionMode.Callback {
            override fun onCreateActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
                menu.add(android.view.Menu.NONE, QUOTE_ITEM, 0, R.string.chat_quote)
                    .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
                return true
            }
            override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu) = false
            override fun onActionItemClicked(mode: android.view.ActionMode, item: android.view.MenuItem): Boolean {
                if (item.itemId != QUOTE_ITEM) return false
                val a = minOf(tv.selectionStart, tv.selectionEnd).coerceAtLeast(0)
                val b = maxOf(tv.selectionStart, tv.selectionEnd).coerceAtMost(tv.text.length)
                val raw = if (b > a) tv.text.substring(a, b) else tv.text.toString()
                val shownStart = if (b > a) a else 0
                val fragment = raw.trim()
                // #160: смещение считаем в полном (не свёрнутом) тексте — свёртка цитат сдвигает индексы.
                val offset = messageText.fullOffset(fragment, shownStart + (raw.length - raw.trimStart().length))
                mode.finish()
                actions.onQuoteFragmentAt(m, fragment, offset)
                return true
            }
            override fun onDestroyActionMode(mode: android.view.ActionMode) {}
        }
    }
    private var own = false
    /** #330: подпись мини-плеера для голосовых этого сообщения. */
    private var voiceTitle: String? = null
    private val messageText = MessageText(text.body, { actions.onOpenUser(it) }, { actions.onHashtag(it) })

    init {
        clipChildren = false
        setPadding(12.dp, 3.dp, 12.dp, 3.dp)
        addView(outer, LayoutParams(WRAP, WRAP))
        outer.clipChildren = false
        avatarCol.clipChildren = false
        avatarCol.addView(channelAvatar, LinearLayout.LayoutParams(34.dp, 34.dp))
        // #45: угловую линию к «Комментариям» у поста не рисуем — связь «канал → комментарии» в ленте чатов.
        treeLine.visibility = View.GONE
        avatarCol.addView(treeLine, LinearLayout.LayoutParams(34.dp, 0, 1f))
        outer.addView(avatarCol, LinearLayout.LayoutParams(34.dp, MATCH).apply { marginEnd = 8.dp })
        outer.addView(column, LinearLayout.LayoutParams(WRAP, WRAP))
        column.addView(bubble, LinearLayout.LayoutParams(WRAP, WRAP))
        bubble.addView(forwarded)
        bubble.addView(sender, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = 2.dp })
        bubble.addView(via, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = 2.dp })
        via.visibility = View.GONE
        reply.addView(replyStripe, LinearLayout.LayoutParams(3.dp, MATCH))
        val replyCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(8.dp, 2.dp, 8.dp, 2.dp) }
        replyCol.addView(replyAuthor); replyCol.addView(replyText)
        reply.addView(replyCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        bubble.addView(reply, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = 6.dp })
        bubble.addView(sticker, LinearLayout.LayoutParams(170.dp, 170.dp))
        bubble.addView(video, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = 4.dp })
        bubble.addView(grid, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = 6.dp })
        bubble.addView(attachments, LinearLayout.LayoutParams(WRAP, WRAP))
        bubble.addView(pollView, LinearLayout.LayoutParams(260.dp, WRAP).apply { bottomMargin = 2.dp })
        pollView.visibility = View.GONE
        bubble.addView(callCard, LinearLayout.LayoutParams(240.dp, WRAP))
        callCard.visibility = View.GONE
        bubble.addView(inviteCard, LinearLayout.LayoutParams(260.dp, WRAP))
        inviteCard.visibility = View.GONE
        bubble.addView(contactCard, LinearLayout.LayoutParams(260.dp, WRAP))
        contactCard.visibility = View.GONE
        // #286: время и галочки — у правого края пузыря, даже если он шире текста (цитата, медиа,
        // минимальная ширина). MATCH_PARENT тут нельзя: LinearLayout с шириной по содержимому не учитывает
        // такие дети, и в группах пузырь сжимался до имени отправителя. Растягивает BubbleColumn.
        bubble.addView(text, LinearLayout.LayoutParams(WRAP, WRAP))
        // #20: карточка превью ссылки под текстом.
        bubble.addView(linkPreview, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = 4.dp })
        linkPreview.visibility = View.GONE
        bubble.addView(previewFooter, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = 3.dp })
        previewFooter.visibility = View.GONE
        previewFooter.reactions = reactionsAfter
        bubble.stretchAlso += previewFooter
        bubble.addView(botButtons, LinearLayout.LayoutParams(WRAP, WRAP))
        botButtons.visibility = View.GONE
        bubble.stretchAlso += botButtons
        // #427: капсулы реакций живут внутри текстового макета — время и галочки уходят под них с анимацией.
        text.reactions = reactionsIn
        bubble.stretch = text
        bubble.stretchAlso += reply // #402: цитата ответа на всю ширину пузыря
        text.meta = meta
        // Кнопка комментариев поста канала (макет §2.4): граница сверху, значок, «N комментариев», стрелка.
        comments.gravity = Gravity.CENTER_VERTICAL
        comments.minimumHeight = 46.dp
        comments.addView(commentsIcon, LinearLayout.LayoutParams(20.dp, 20.dp))
        comments.addView(commentsLabel, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = 10.dp })
        comments.addView(commentsArrow, LinearLayout.LayoutParams(18.dp, 18.dp))
        commentsIcon.setImageResource(R.drawable.ic_comment)
        commentsArrow.setImageResource(R.drawable.ic_arrow_right)
        column.addView(bareMeta, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = 2.dp })
        column.addView(reactions, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = 4.dp })
        column.addView(comments, LinearLayout.LayoutParams(WRAP, WRAP))

        val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val m = msg ?: return true
                // #584: тап по карточке звонка — перезвон (ChatScreen в режиме выделения вместо этого переключает выбор).
                if (m.call != null && !m.deleted && callCard.visibility == View.VISIBLE && hitView(callCard, e)) actions.onCallBack(m)
                else if (m.contact != null && !m.deleted && contactCard.visibility == View.VISIBLE && hitView(contactCard, e) && contactCard.model?.showWrite == true) actions.onContactWrite(m, m.contact)
                else actions.onTap(m, bubble)
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean { msg?.let { actions.onDoubleTap(it) }; return true }
            override fun onLongPress(e: MotionEvent) { longPress(e.rawX, e.rawY) }
        })
        val touch = OnTouchListener { _, e -> detector.onTouchEvent(e) }
        setOnTouchListener(touch)
        bubble.setOnTouchListener(touch)
        // #286: setOnLongClickListener(null) делал текст long-clickable — он забирал касание, и удержание
        // по тексту пузыря ничего не делало. Текст не кликабелен: касания идут в детектор пузыря.
        text.body.isLongClickable = false
        text.body.isClickable = false
        reply.setOnClickListener { msg?.let { m -> m.replyTo?.let { actions.onQuoteClick(it.id, m.quoteText, m.quoteOffset) } } }
        reply.setOnLongClickListener { longPress(); true }
        sender.setOnLongClickListener { longPress(); true }
        comments.setOnClickListener { msg?.let { actions.onComments(it) } }
    }

    /** Касание пришло в координатах пузыря/строки; сравниваем с экранными границами карточки звонка. */
    private fun hitView(v: View, e: MotionEvent): Boolean {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return e.rawX >= loc[0] && e.rawX <= loc[0] + v.width && e.rawY >= loc[1] && e.rawY <= loc[1] + v.height
    }

    fun bind(m: MessageResponse, s: MessageBindState) {
        if (msg?.id != m.id) botButtons.setPending(null)
        text.resetMetaAnim(msg?.id == m.id)
        previewFooter.resetMetaAnim(msg?.id == m.id)
        msg = m
        val p = Theme.palette
        own = m.senderId == s.selfId
        val chat = s.chat
        val channelPost = chat?.type == "CHANNEL" && m.parentMessageId == null && !m.deleted
        val stickerAtt = m.attachments.firstOrNull { it.isSticker }
        val noteAtt = m.attachments.firstOrNull { it.kind == "VIDEO_MESSAGE" }
        val bodyBlank = m.body.isNullOrBlank()
        val bare = !m.deleted && bodyBlank && (stickerAtt != null || m.stickerId != null || noteAtt != null) && !channelPost
        // #261: посты канала не растягиваются на всю ширину — как обычные пузыри (минус колонка аватара).
        val maxW = if (channelPost) minOf(480.dp, ((s.listWidth - 24.dp - 42.dp) * 0.86f).toInt()) else ((s.listWidth - 24.dp) * 0.78f).toInt()

        // Выравнивание и подсветка строки (#43: вся строка — зона нажатия).
        (outer.layoutParams as LayoutParams).gravity = if (own && !channelPost) Gravity.END else Gravity.START
        avatarCol.visibility = if (channelPost) View.VISIBLE else View.GONE
        if (channelPost && chat != null) {
            channelAvatar.set(chat.title ?: "", chat.id, ru.spiritus.android.ui.Images.versioned(chat.avatarUrl?.let { u -> env.vmOrNull?.api?.absoluteUrl(u) }, chat.updatedAt), env.scope)
            treeLine.color = p.line.let { ru.spiritus.android.ui.kit.blend(it, p.muted, 0.5f) }
        }
        column.gravity = if (own && !channelPost) Gravity.END else Gravity.START
        setBackgroundColor(if (s.highlighted || s.selected) withAlpha(p.accent, 0.14f) else 0)

        val fg = if (own && !channelPost) p.onBubbleOut else p.onBubbleIn
        val bg = if (own && !channelPost) p.bubbleOut else p.bubbleIn
        val r = 18f.dp; val tail = 4f.dp
        bubble.background = when {
            bare -> null
            channelPost -> roundRect(bg, r)
            own -> roundRect(bg, floatArrayOf(r, r, r, r, tail, tail, r, r))
            else -> roundRect(bg, floatArrayOf(r, r, r, r, r, r, tail, tail))
        }
        val padH = if (channelPost) 16.dp else 12.dp
        bubble.setPadding(if (bare) 0 else padH, if (bare) 0 else if (channelPost) 12.dp else 8.dp, if (bare) 0 else padH, if (bare) 0 else if (channelPost) 12.dp else 8.dp)
        bubble.layoutParams = (bubble.layoutParams as LinearLayout.LayoutParams).apply { width = WRAP }
        // #261: цитата ответа в узком пузыре выглядела плохо — минимальная ширина; у поста — чуть шире.
        bubble.minimumWidth = when { bare -> 0; channelPost -> 220.dp; m.replyTo != null && !m.deleted -> 190.dp; else -> 0 }
        text.maxWidthPx = maxW - padH * 2

        // Переслано / автор в группе.
        forwarded.visibility = if (!m.forwardedFromNickname.isNullOrBlank()) View.VISIBLE else View.GONE
        forwarded.text = context.getString(R.string.chat_forwarded_from, m.forwardedFromNickname ?: "")
        forwarded.setTextColor(if (own && !channelPost) fg else p.link)
        val showName = chat != null && chat.type != "DIRECT" && chat.type != "SELF" && chat.type != "CHANNEL" && !own && !m.deleted
        val participant = chat?.participants?.firstOrNull { it.userId == m.senderId }
        voiceTitle = if (own) context.getString(R.string.voice_bar_you) else participant?.displayName ?: chat?.title
        sender.visibility = if (showName && participant != null) View.VISIBLE else View.GONE
        sender.text = participant?.displayName
        // #433: у стикера/кружка нет пузыря — имя автора в группе показываем плашкой над ним.
        if (bare) {
            sender.setTextColor(p.onChip)
            sender.background = roundRect(withAlpha(p.chip, 0.9f), 8f.dp)
            sender.setPadding(6.dp, 1.dp, 6.dp, 1.dp)
        } else {
            sender.setTextColor(avatarColor(m.senderId))
            sender.background = null
            sender.setPadding(0, 0, 0, 0)
        }
        sender.setOnClickListener { actions.onOpenUser(m.senderId) }

        // #692: «via @bot» и inline-кнопки — только при features.bots.
        val botsOn = env.botsOn
        sender.setNameBadge(participant?.isBot == true, participant?.isSystem == true, p.link, botsOn)
        val viaName = m.viaBot?.username?.takeIf { botsOn && !m.deleted && !bare }
        via.visibility = if (viaName != null) View.VISIBLE else View.GONE
        if (viaName != null) {
            via.text = context.getString(R.string.bot_via, viaName)
            via.setTextColor(if (own && !channelPost) withAlpha(fg, 0.7f) else p.muted)
        }
        val rows = if (botsOn && !m.deleted && m.poll == null) ru.spiritus.android.core.parseInlineKeyboard(m.replyMarkup) else emptyList()
        botButtons.bind(rows)

        // Цитата ответа (#8).
        val rp = m.replyTo?.takeIf { !m.deleted }
        reply.visibility = if (rp != null) View.VISIBLE else View.GONE
        if (rp != null) {
            replyStripe.background = roundRect(if (own && !channelPost) fg else p.brand, 2f.dp)
            reply.background = roundRect(withAlpha(if (own && !channelPost) fg else p.brand, 0.12f), 8f.dp)
            replyAuthor.text = replyAuthor(context, rp, chat, s.selfId)
            replyAuthor.setTextColor(if (own && !channelPost) fg else p.link)
            val qt = m.quoteText?.takeIf { it.isNotBlank() }
            if (qt != null) {
                // #160: цитата фрагмента — до 4 строк, длиннее сворачивается; нажатие на текст раскрывает/сворачивает.
                val long = qt.lines().size > QUOTE_COLLAPSE_LINES
                val open = long && m.id in expandedQuoteHeads
                replyText.setSingleLine(false)
                replyText.maxLines = if (open) Int.MAX_VALUE else QUOTE_COLLAPSE_LINES
                replyText.ellipsize = android.text.TextUtils.TruncateAt.END
                replyText.text = qt
                replyText.setOnClickListener {
                    if (long) {
                        if (m.id in expandedQuoteHeads) expandedQuoteHeads.remove(m.id) else expandedQuoteHeads.add(m.id)
                        bind(m, s)
                    } else actions.onQuoteClick(rp.id, m.quoteText, m.quoteOffset)
                }
            } else {
                replyText.singleLine()
                replyText.text = replySnippet(context, rp)
                replyText.setOnClickListener { actions.onReplyClick(rp.id) }
            }
            replyText.setOnLongClickListener { longPress(); true }
            replyText.setTextColor(fg)
            replyText.maxWidth = maxW - 40.dp
        }

        // Содержимое.
        sticker.visibility = View.GONE; video.visibility = View.GONE; grid.visibility = View.GONE
        attachments.removeAllViews()
        attachments.visibility = View.GONE
        if (!m.deleted && !m.isUnsupported) {
            if (stickerAtt != null || m.stickerId != null) {
                sticker.visibility = View.VISIBLE
                sticker.bind(stickerAtt)
            } else {
                val images = m.attachments.filter { it.isImage && !it.isSticker }
                if (images.isNotEmpty()) {
                    grid.visibility = View.VISIBLE
                    grid.bind(images, maxW - (if (bare) 0 else padH * 2))
                    (grid.layoutParams as LinearLayout.LayoutParams).width = LinearLayout.LayoutParams.WRAP_CONTENT
                }
                val videos = m.attachments.filter { it.isVideo && !it.isImage }
                videos.firstOrNull()?.let { v ->
                    video.visibility = View.VISIBLE
                    video.maxWidth = if (v.kind == "VIDEO_MESSAGE") 280.dp else maxW - padH * 2
                    video.bind(v)
                }
                for (att in m.attachments) {
                    if (att in images || att in videos) continue
                    addAttachment(att, maxW - padH * 2)
                }
            }
        }

        // Текст и время.
        val bodyText: String? = when {
            m.deleted -> context.getString(R.string.chat_deleted_message)
            m.isUnsupported -> context.getString(R.string.chat_unsupported_message)
            m.poll != null -> null // #327: вопрос показывает PollView
            m.call != null -> callBubbleText(m.call, own) // #467: итог звонка
            m.invite != null -> null // #572: название и подписи показывает InviteCardView
            m.contact != null -> null // #586: показывает ContactCardView
            // #318: присланный фон — карточка вместо служебного текста (тап — «Применить»).
            ru.spiritus.android.core.ChatBackgroundSpec.parseShare(m.body) != null -> context.getString(R.string.bg_shared_card)
            else -> m.body?.takeIf { it.isNotBlank() }
        }
        val metaText = buildString {
            if (m.editedAt != null && !m.deleted) append(context.getString(R.string.chat_edited)).append(" ")
            append(formatTimeOfDay(m.createdAt, localeOf(context)))
        }
        // #299: в каналах галочек прочтения нет (у поста — просмотры), в «Избранном» — тоже.
        val ticks = own && !m.deleted && chat?.type != "SELF" && chat?.type != "CHANNEL"
        val tickIcon = when { !ticks -> 0; m.readCount > 0 -> R.drawable.ic_done_all; else -> R.drawable.ic_check }
        val metaColor = withAlpha(fg, 0.7f)
        // #327: опрос или список задач — вместо текста.
        val poll = m.poll.takeIf { !m.deleted }
        pollView.visibility = if (poll != null) View.VISIBLE else View.GONE
        if (poll != null) pollView.bind(m, poll, own)
        // #584: итог звонка — карточка (иконка, заголовок, «время · длительность», «перезвонить»); тап = перезвон.
        val callInfo = m.call.takeIf { !m.deleted }
        callCard.visibility = if (callInfo != null) View.VISIBLE else View.GONE
        if (callInfo != null) {
            val dur = if (callInfo.durationSec > 0) ru.spiritus.android.ui.call.callClock(callInfo.durationSec * 1000) else null
            val time = formatTimeOfDay(m.createdAt, localeOf(context))
            callCard.bind(callInfo, own, callTitle(callInfo, own), if (dur != null) "$time · $dur" else time, fg, p.danger)
        }
        // #572: карточка-приглашение; кнопки — только адресату с PENDING.
        val invite = m.invite.takeIf { !m.deleted }
        inviteCard.visibility = if (invite != null) View.VISIBLE else View.GONE
        if (invite != null) {
            val url = ru.spiritus.android.ui.Images.versioned(invite.avatarUrl?.let { u -> env.vmOrNull?.api?.absoluteUrl(u) }, null)
            inviteCard.bind(invite, s.selfId, fg, url, env.scope)
        }
        // #586: карточка контакта; имя и аватар уже посчитаны сервером для меня.
        val contact = m.contact.takeIf { !m.deleted }
        contactCard.visibility = if (contact != null) View.VISIBLE else View.GONE
        if (contact != null) {
            val url = ru.spiritus.android.ui.Images.versioned(contact.avatarUrl?.let { u -> env.vmOrNull?.api?.absoluteUrl(u) }, contact.updatedAt)
            contactCard.bind(contact, s.selfId, fg, url, env.scope)
        }
        text.body.setTextColor(fg)
        text.body.setTypeface(typefaceFor(400, italic = m.deleted || m.isUnsupported))
        text.body.setTextIsSelectable(s.textSelectable)
        if (s.textSelectable) installQuoteMenu(m)
        if (bodyText != null && !m.deleted && !m.isUnsupported && m.call == null) {
            val mentionParticipants = if (chat?.type == "GROUP" || chat?.type == "CHANNEL") chat.participants else emptyList()
            messageText.set(bodyText, mentionParticipants, p, fg, key = m.id, quoteText = s.quoteText, quoteOffset = s.quoteOffset)
        } else text.body.text = bodyText
        val lp = m.linkPreview.takeIf { !m.deleted && !m.isUnsupported && !bare && ru.spiritus.android.ui.isOpenableWebUrl(it?.url) }
        linkPreview.visibility = if (lp != null) View.VISIBLE else View.GONE
        if (lp == null) linkPreview.reset()
        else {
            linkPreview.layoutParams = (linkPreview.layoutParams as LinearLayout.LayoutParams).apply { width = minOf(maxW - padH * 2, 300.dp) }
            // #508: внутренний радиус карточки = радиус пузыря − боковой отступ (концентрические скругления)
            linkPreview.cornerRadius = (r - padH).coerceAtLeast(4f.dp)
            linkPreview.bind(m, lp, if (own && !channelPost) fg else p.link, fg)
        }
        // #508: время и реакции — под карточкой превью; без превью — как раньше, в тексте.
        val footerOn = lp != null && !bare
        previewFooter.visibility = if (footerOn) View.VISIBLE else View.GONE
        if (footerOn != metaInFooter) {
            metaInFooter = footerOn
            if (footerOn) { text.meta = null; previewFooter.meta = meta } else { previewFooter.meta = null; text.meta = meta }
        }
        previewFooter.maxWidthPx = maxW - padH * 2
        if (bare) {
            text.visibility = View.GONE
            bareMeta.visibility = View.VISIBLE
            bareMeta.text = metaText
            bareMeta.setTextColor(p.onChip)
            bareMeta.background = roundRect(withAlpha(p.chip, 0.9f), 8f.dp)
            bareMeta.setPadding(6.dp, 1.dp, 6.dp, 1.dp)
            setTickIcon(bareMeta, tickIcon, p.onChip)
        } else {
            bareMeta.visibility = View.GONE
            text.visibility = View.VISIBLE
            text.body.visibility = if (bodyText != null && callInfo == null) View.VISIBLE else View.GONE
            meta.setTextColor(metaColor)
            if (channelPost) {
                // #404: просмотры поста — глаз и число прочитавших подписчиков (readCount с сервера)
                meta.text = ru.spiritus.android.ui.compactCount(m.readCount) + "  " + metaText
                val eye = context.getDrawable(R.drawable.ic_eye)!!.mutate().apply { setBounds(0, 0, 14.dp, 14.dp); setTint(metaColor) }
                meta.setCompoundDrawables(eye, null, null, null)
                meta.compoundDrawablePadding = 3.dp
                meta.contentDescription = context.resources.getQuantityString(R.plurals.channel_views, m.readCount.toInt().coerceAtMost(Int.MAX_VALUE), m.readCount) + ", " + metaText
            } else {
                meta.text = metaText
                meta.contentDescription = null
                setTickIcon(meta, tickIcon, if (own && m.isReadByAll) fg else metaColor)
            }
        }

        // Комментарии поста канала (#83: непрочитанные — акцентом).
        comments.visibility = if (channelPost) View.VISIBLE else View.GONE
        if (channelPost) {
            comments.background = null
            comments.minimumHeight = 36.dp
            comments.setPadding(4.dp, 0, 8.dp, 0)
            treeLine.cornerFromBottom = 18.dp
            commentsLabel.text = when {
                m.unreadCommentCount > 0 -> context.resources.getQuantityString(R.plurals.redesign_comments_new, m.unreadCommentCount.toInt(), m.commentCount.toInt(), m.unreadCommentCount.toInt())
                m.commentCount > 0 -> context.resources.getQuantityString(R.plurals.redesign_comments, m.commentCount.toInt(), m.commentCount.toInt())
                else -> context.getString(R.string.redesign_comment_action)
            }
            commentsLabel.setTextColor(p.link)
            commentsIcon.imageTintList = android.content.res.ColorStateList.valueOf(p.link)
            commentsArrow.imageTintList = android.content.res.ColorStateList.valueOf(p.link)
            comments.background = rippleBg(null, 18f.dp)
        }

        // Реакции (#9, #408): капсулы внутри пузыря под текстом (у стикеров и кружков — под ними). Эмодзи и аватарки
        // поставивших, если их немного (сервер присылает userIds), иначе — число; в постах канала — всегда число.
        // Моя — заметнее. Тап — поставить/снять, долгое — кто поставил.
        reactions.removeAllViews(); reactionsIn.removeAllViews(); reactionsAfter.removeAllViews()
        val hasReactions = !m.deleted && m.reactions.isNotEmpty()
        val box = if (bare) reactions else if (footerOn) reactionsAfter else reactionsIn
        reactions.visibility = if (hasReactions && bare) View.VISIBLE else View.GONE
        reactionsIn.visibility = if (hasReactions && !bare && !footerOn) View.VISIBLE else View.GONE
        reactionsAfter.visibility = if (hasReactions && footerOn) View.VISIBLE else View.GONE
        val pillTone = if (bare) p.chip else if (own && !channelPost) fg else p.accent
        for (rc in m.reactions) {
            val users = if (channelPost) emptyList() else rc.userIds.mapNotNull { id -> chat?.participants?.firstOrNull { it.userId == id } }
            val chip = ReactionPill(context, rc.emoji, if (users.isEmpty()) rc.count else null, if (bare) p.onChip else fg,
                withAlpha(pillTone, if (rc.mine) 0.30f else 0.14f), if (rc.mine) withAlpha(pillTone, 0.55f) else 0)
            for (u in users.take(3)) chip.addAvatar { av ->
                av.set(u.displayName.ifBlank { u.username }, u.userId,
                    ru.spiritus.android.ui.Images.versioned(u.avatarUrl?.let { url -> env.vmOrNull?.api?.absoluteUrl(url) }, u.updatedAt), env.scope)
            }
            chip.setOnClickListener { actions.onReact(m, rc.emoji) }
            // #404: в посте канала реакции анонимны — список поставивших только модераторам
            if (ru.spiritus.android.ui.canSeeReactors(m, chat?.type, chat?.role)) chip.setOnLongClickListener { actions.onReactionUsers(m, rc.emoji); true }
            else chip.setOnLongClickListener(null)
            box.addView(chip)
        }
        contentDescription = (participant?.displayName?.let { "$it: " } ?: "") + (bodyText ?: "") + ", " + metaText
    }

    private fun setTickIcon(tv: TextView, icon: Int, color: Int) {
        if (icon == 0) { tv.setCompoundDrawables(null, null, null, null); return }
        val d = context.getDrawable(icon)!!.mutate()
        d.setBounds(0, 0, 15.dp, 15.dp)
        d.setTint(color)
        tv.setCompoundDrawables(null, null, d, null)
        tv.compoundDrawablePadding = 3.dp
    }

    /** #467: «Исходящий/Входящий/Пропущенный/Отменённый звонок · м:сс». */
    private fun callTitle(info: ru.spiritus.android.data.CallInfo, own: Boolean): String {
        val res = when (info.reason?.uppercase()) {
            "MISSED" -> R.string.call_msg_missed
            "CANCELLED" -> if (own) R.string.call_msg_cancelled else R.string.call_msg_missed // #522: получателю — пропущенный
            "DECLINED" -> R.string.call_msg_declined
            "FAILED", "BUSY" -> R.string.call_msg_failed
            else -> if (info.video) R.string.call_msg_video else if (own) R.string.call_msg_outgoing else R.string.call_msg_incoming
        }
        return context.getString(res)
    }

    private fun callBubbleText(info: ru.spiritus.android.data.CallInfo, own: Boolean): String {
        val title = callTitle(info, own)
        return if (info.durationSec > 0) {
            context.getString(R.string.call_msg_with_duration, title, ru.spiritus.android.ui.call.callClock(info.durationSec * 1000))
        } else title
    }

    private fun addAttachment(att: AttachmentResponse, width: Int) {
        attachments.visibility = View.VISIBLE
        // #329: музыка (не голосовое) — карточка трека.
        val v: View = if (att.kind == "AUDIO") MusicView(context, env).apply {
            bind(att, own)
            meta = { VoicePlayer.Meta(msg?.chatId, trackTitle(att.fileName).let { (a, t) -> if (a != null) "$a — $t" else t }) }
        } else if (att.isAudio) VoiceView(context, env).apply {
            bind(att, own)
            onUserPlay = { actions.onVoicePlay(it) }
            meta = { VoicePlayer.Meta(msg?.chatId, voiceTitle) }
        } else FileView(context, env).apply { bind(att, own) }
        attachments.addView(v, LinearLayout.LayoutParams(if (att.isAudio) WRAP else width.coerceAtMost(280.dp), WRAP).apply { bottomMargin = 4.dp })
    }

}

/**
 * Текст пузыря со временем «в хвосте» последней строки (как в Telegram): если время помещается
 * справа от последней строки — оно там, иначе — на отдельной строке справа.
 */
class BubbleTextLayout(context: Context) : ViewGroup(context) {
    val body: TextView = context.textView(null, Type.Bubble)
    var meta: TextView? = null
        set(v) { field?.let { removeView(it) }; field = v; v?.let { addView(it) } }
    var maxWidthPx = Int.MAX_VALUE
    /** Капсулы реакций: идут под текстом, а время/галочки — под ними (#427). */
    var reactions: View? = null
        set(v) { field?.let { removeView(it) }; field = v; v?.let { addView(it, 1) } }

    init { addView(body) }

    private val vGap = 3.dp          // отступ времени от текста
    private val reactionsGap = 7.dp  // отступ капсул от текста
    private var rTop = 0
    private var metaTop = 0
    private var lastMetaTop = -1

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val exact = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
        val limit = minOf(MeasureSpec.getSize(widthMeasureSpec).let { if (it == 0) Int.MAX_VALUE else it }, maxWidthPx)
        val m = meta
        val unspec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        m?.measure(unspec, unspec)
        val mw = (m?.measuredWidth ?: 0) + 6.dp
        val mh = m?.measuredHeight ?: 0
        val rv = reactions?.takeIf { it.visibility != View.GONE }
        val bodyShown = body.visibility != View.GONE
        var w = mw
        var y = 0
        var inlineMeta = false
        if (bodyShown) {
            body.measure(MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST), unspec)
            val layout = body.layout
            val lastLineW = if (layout != null && layout.lineCount > 0) layout.getLineWidth(layout.lineCount - 1).toInt() else body.measuredWidth
            val rtl = layout != null && layout.lineCount > 0 && layout.getParagraphDirection(layout.lineCount - 1) == android.text.Layout.DIR_RIGHT_TO_LEFT
            inlineMeta = rv == null && !rtl && lastLineW + mw <= limit
            w = maxOf(body.measuredWidth, if (inlineMeta) lastLineW + mw else mw)
            y = body.measuredHeight
        }
        if (rv != null) {
            rv.measure(MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST), unspec)
            y += reactionsGap // и без текста: сверху всегда другой блок (опрос, вложение)
            rTop = y
            y += rv.measuredHeight
            w = maxOf(w, rv.measuredWidth)
        }
        inline = inlineMeta
        val h: Int
        if (!bodyShown && rv == null) {
            metaTop = 0; h = mh
        } else if (inlineMeta) {
            h = y + vGap - 1.dp   // время в строке с текстом, но чуть ниже
            metaTop = h - mh
        } else {
            metaTop = y + vGap
            h = metaTop + mh
        }
        // Пузырь шире текста — занимаем его ширину (время и галочки уходят к правому краю).
        setMeasuredDimension(if (exact) MeasureSpec.getSize(widthMeasureSpec) else w, h)
    }

    private var inline = true

    /** Новая привязка (переиспользование строки): без анимации от положения прошлого сообщения. */
    fun resetMetaAnim(sameMessage: Boolean) {
        if (sameMessage) return
        meta?.animate()?.cancel(); meta?.translationY = 0f; lastMetaTop = -1
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val m = meta
        val w = r - l
        if (body.visibility != View.GONE) body.layout(0, 0, body.measuredWidth, body.measuredHeight)
        reactions?.takeIf { it.visibility != View.GONE }?.let { it.layout(0, rTop, it.measuredWidth, rTop + it.measuredHeight) }
        if (m != null) {
            m.layout(w - m.measuredWidth, metaTop, w, metaTop + m.measuredHeight)
            // #427: время плавно (но быстро) переезжает под капсулу реакций и обратно.
            val prev = lastMetaTop
            if (prev >= 0 && prev != metaTop && isLaidOut) {
                m.animate().cancel()
                m.translationY = (prev + m.translationY - metaTop)
                m.animate().translationY(0f).setDuration(180)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
            lastMetaTop = metaTop
        }
    }
}

/** Перенос дочерних элементов по строкам (чипы реакций). */
class FlowLayout(context: Context, private val gap: Int) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val max = MeasureSpec.getSize(widthMeasureSpec).let { if (it == 0) Int.MAX_VALUE else it }
        var x = 0; var y = 0; var rowH = 0; var w = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            fun spec(v: Int?) = if (v != null && v > 0) MeasureSpec.makeMeasureSpec(v, MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            c.measure(spec(lp?.width), spec(lp?.height))
            if (x > 0 && x + c.measuredWidth > max) { y += rowH + gap; x = 0; rowH = 0 }
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
            w = maxOf(w, x - gap)
        }
        setMeasuredDimension(w, y + rowH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val max = r - l
        var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (x > 0 && x + c.measuredWidth > max) { y += rowH + gap; x = 0; rowH = 0 }
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            x += c.measuredWidth + gap
            rowH = maxOf(rowH, c.measuredHeight)
        }
    }
}


/** Угловая линия иерархии (как в проводнике): от аватара канала вниз и вправо к «Комментариям». */
class TreeLineView(context: Context) : View(context) {
    var color: Int = 0; set(v) { field = v; paint.color = v; invalidate() }
    var cornerFromBottom: Int = 0; set(v) { field = v; invalidate() }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 2f.dp; strokeCap = android.graphics.Paint.Cap.ROUND
    }
    private val path = android.graphics.Path()

    override fun onDraw(canvas: android.graphics.Canvas) {
        val x = width / 2f
        val y = (height - cornerFromBottom).toFloat().coerceAtLeast(6f.dp)
        val r = 8f.dp
        path.reset()
        path.moveTo(x, 4f.dp)
        path.lineTo(x, y - r)
        path.quadTo(x, y, x + r, y)
        path.lineTo(width.toFloat() + 8f.dp, y)
        canvas.drawPath(path, paint)
    }
}

/**
 * Колонка пузыря: ширина — по самому широкому ребёнку, а [stretch] (текст со временем) и [stretchAlso]
 * (#402: плашка ответа) затем дотягиваются до этой ширины — время и галочки у правого края (#286), цитата
 * на всю ширину пузыря (без MATCH_PARENT: LinearLayout с шириной по содержимому его не учитывает).
 */
class BubbleColumn(context: Context) : LinearLayout(context) {
    var stretch: View? = null
    val stretchAlso = mutableListOf<View>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val inner = measuredWidth - paddingLeft - paddingRight
        val narrow = (listOfNotNull(stretch) + stretchAlso).filter { v ->
            val lp = v.layoutParams as LayoutParams
            v.visibility != View.GONE && v.measuredWidth + lp.leftMargin + lp.rightMargin < inner
        }
        if (narrow.isEmpty()) return
        val old = narrow.map { (it.layoutParams as LayoutParams).width }
        for (v in narrow) (v.layoutParams as LayoutParams).let { it.width = inner - it.leftMargin - it.rightMargin }
        super.onMeasure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), heightMeasureSpec)
        narrow.forEachIndexed { i, v -> (v.layoutParams as LayoutParams).width = old[i] }
    }
}

/** #324: пункт «Цитировать» в меню выделения текста. */
private const val QUOTE_ITEM = 0x5150

/**
 * #408/#426: капсула реакции — скругление на всю высоту (~28 dp), полупрозрачный фон в тон пузыря, отступы 3–5 dp;
 * эмодзи 16 sp и справа — круглые аватарки поставивших (с наложением) или число.
 */
@SuppressLint("ViewConstructor")
class ReactionPill(context: Context, emoji: String, count: Long?, textColor: Int, fill: Int, stroke: Int) : LinearLayout(context) {
    private val avatars = LinearLayout(context).apply { orientation = HORIZONTAL }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 28.dp
        setPadding(5.dp, 3.dp, 4.dp, 3.dp)
        background = roundRect(fill, 999f, stroke, if (stroke != 0) 1.dp else 0)
        val e = context.textView(emoji, Type.Body).apply { textSize = 16f; includeFontPadding = false }
        addView(e, LayoutParams(WRAP, WRAP))
        if (count != null) {
            addView(context.textView(count.toString(), Type.Tab).apply { setTextColor(textColor) },
                LayoutParams(WRAP, WRAP).apply { marginStart = 5.dp; marginEnd = 4.dp })
        }
        addView(avatars, LayoutParams(WRAP, WRAP).apply { marginStart = 5.dp })
        contentDescription = if (count != null) "$emoji $count" else emoji
    }

    /** Аватарка поставившего (до трёх, следующие наползают на предыдущую). */
    fun addAvatar(bind: (ru.spiritus.android.ui.widgets.AvatarView) -> Unit) {
        val av = ru.spiritus.android.ui.widgets.AvatarView(context, 20.dp)
        avatars.addView(av, LayoutParams(20.dp, 20.dp).apply { if (avatars.childCount > 0) marginStart = (-6).dp })
        bind(av)
    }
}
