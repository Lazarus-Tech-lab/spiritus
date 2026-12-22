package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import ru.spiritus.android.R
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount
import ru.spiritus.android.data.ReplyPreview
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.formatTimeOfDay
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.widgets.FlowLayout
import ru.spiritus.android.ui.widgets.authorColor

/** Что строке сообщения нужно от экрана (лента чата, комментарии). */
interface RowHost {
    val screen: AppScreen
    val vm: MainViewModel
    val scope: CoroutineScope
    val player: VoicePlayer
    val chat: ChatResponse?
    val selfId: String?
    val secretKey: ByteArray?
    /** Ширина ленты — от неё считается предел пузыря. */
    val rowWidth: Int
    val selecting: Boolean get() = false
    fun onTap(m: MessageResponse) {}
    fun onLong(m: MessageResponse, row: MessageRow) {}
    fun onDouble(m: MessageResponse) {}
    fun canReply(m: MessageResponse): Boolean = false
    fun onSwipeReply(m: MessageResponse) {}
    fun onReact(m: MessageResponse, emoji: String) {}
    fun onReactionUsers(m: MessageResponse) {}
    fun onQuote(messageId: String) {}
    fun onUser(userId: String) {}
    val onHashtag: ((String) -> Unit)? get() = null
    /** null — кнопки комментариев под постом нет. */
    val onComments: ((MessageResponse) -> Unit)? get() = null
    fun onImage(m: MessageResponse, att: AttachmentResponse) {}
    fun onSticker(att: AttachmentResponse) {}
}

/** Состояние строки, не входящее в само сообщение. */
data class RowState(val highlighted: Boolean = false, val selected: Boolean = false, val selectable: Boolean = false)

/**
 * Строка сообщения. Вся ширина ленты — зона нажатия и подсветка (#43); свайп влево — ответ (#8);
 * долгое нажатие — меню; двойной тап — быстрая реакция (#9). Каркас пузыря строится один раз,
 * вложения пересобираются, только если изменились сами (реакция не обрывает видео).
 */
@SuppressLint("ViewConstructor")
class MessageRow(context: Context, private val host: RowHost) : FrameLayout(context) {
    private var msg: MessageResponse? = null
    private var state = RowState()
    val bubble = MaxWidthColumn(context)
    private val author = bubble.text("", Type.Section) { singleLine(); margins(bottom = 4.dp) }
    private val forwarded = bubble.text("", Type.Caption) { singleLine(); margins(bottom = 4.dp) }
    private val quote = QuoteView(context).also { bubble.add(it, MATCH, WRAP) { margins(bottom = 6.dp) } }
    private val media = bubble.vbox(WRAP, WRAP)
    private val body = MessageTextView(context).also { bubble.add(it, WRAP, WRAP) }
    private val chips = FlowLayout(context).also { bubble.add(it, WRAP, WRAP) { margins(top = 6.dp) } }
    private val meta: LinearLayout
    private lateinit var time: TextView
    private lateinit var lock: ImageView
    private lateinit var ticks: ImageView
    private val comments: TextView
    private val check = ImageView(context)
    private val arrow = ImageView(context)
    private var mediaKey: List<Any?>? = null

    init {
        clipChildren = false
        meta = bubble.hbox(WRAP, WRAP) {
            (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.END
            margins(top = 3.dp)
            lock = icon(R.drawable.ic_lock, 12.dp) { margins(end = 3.dp) }
            time = text("", Type.Time)
            ticks = icon(R.drawable.ic_check, 15.dp) { margins(start = 4.dp) }
        }
        comments = bubble.text("", Type.Strong, MATCH, 46.dp) {
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { msg?.let { m -> host.onComments?.invoke(m) } }
        }
        check.setImageResource(R.drawable.ic_check)
        check.scaleType = ImageView.ScaleType.CENTER_INSIDE
        check.pad(3.dp)
        addView(check, LayoutParams(22.dp, 22.dp, Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = 4.dp })
        arrow.setImageResource(R.drawable.ic_reply)
        arrow.scaleType = ImageView.ScaleType.CENTER
        arrow.alpha = 0f
        addView(arrow, LayoutParams(36.dp, 36.dp, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = 6.dp })
        addView(bubble, LayoutParams(WRAP, WRAP))
        quote.setOnClickListener { if (!host.selecting) msg?.replyTo?.let { host.onQuote(it.id) } else msg?.let { host.onTap(it) } }
        body.onUser = { host.onUser(it) }
        body.onLong = { longPress() }
        // Долгое нажатие из TalkBack.
        setOnLongClickListener { longPress(); true }
    }

    private fun longPress() { msg?.let { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); host.onLong(it, this) } }

    fun bind(m: MessageResponse, st: RowState) {
        val changed = msg?.id != m.id
        msg = m
        state = st
        if (changed) { bubble.translationX = 0f; arrow.alpha = 0f }
        val p = Theme.palette
        val chat = host.chat
        val mine = m.senderId == host.selfId
        val type = chat?.type
        val post = type == "CHANNEL" && m.parentMessageId == null
        val single = m.attachments.singleOrNull()
        // Стикер и кружок — без пузыря.
        val bare = (single?.isSticker == true || single?.kind == "VIDEO_MESSAGE" || (m.stickerId != null && m.attachments.isEmpty())) && m.body.isNullOrBlank()
        val out = mine && !post
        val fg = if (bare) p.text else if (out) p.onBubbleOut else p.onBubbleIn
        val link = if (out && !bare) p.onBubbleOut else p.link
        setBackgroundColor(if (st.highlighted || st.selected) withAlpha(p.accent, 0.10f) else Color.TRANSPARENT)

        val tabletPost = post && host.rowWidth > 600.dp
        bubble.maxWidthPx = if (post) (if (tabletPost) 480.dp else host.rowWidth) else minOf(460.dp, (host.rowWidth * 0.78f).toInt())
        // Присваивание, а не правка на месте: без requestLayout() отступ режима выбора не применялся и не снимался.
        bubble.layoutParams = (bubble.layoutParams as LayoutParams).apply {
            width = if (post && !bare) MATCH else WRAP
            gravity = if (out) Gravity.END else Gravity.START
            marginStart = if (host.selecting) 32.dp else 0
        }
        bubble.background = when {
            bare -> null
            post -> roundRect(p.bubbleIn, 18f.dp)
            out -> roundRect(p.bubbleOut, floatArrayOf(18f.dp, 18f.dp, 18f.dp, 18f.dp, 4f.dp, 4f.dp, 18f.dp, 18f.dp))
            else -> roundRect(p.bubbleIn, floatArrayOf(18f.dp, 18f.dp, 18f.dp, 18f.dp, 18f.dp, 18f.dp, 4f.dp, 4f.dp))
        }
        if (bare) bubble.pad(0) else if (post) bubble.pad(16.dp, 12.dp, 16.dp, if (host.onComments == null) 12.dp else 0) else bubble.pad(12.dp, 8.dp)

        val name = chat?.participants?.firstOrNull { it.userId == m.senderId }
        author.visible = !mine && type != "DIRECT" && type != "SECRET" && type != "SELF"
        author.text = name?.let { it.displayName.ifBlank { it.username } } ?: context.getString(R.string.common_username)
        author.setTextColor(authorColor(m.senderId, p.dark))
        author.setOnClickListener { if (host.selecting) host.onTap(m) else host.onUser(m.senderId) }

        forwarded.visible = m.forwardedFromNickname != null
        forwarded.text = m.forwardedFromNickname?.let { context.getString(R.string.chat_forwarded_from, it) }
        forwarded.setTextColor(withAlpha(fg, 0.75f))

        quote.visible = m.replyTo != null
        m.replyTo?.let { quote.bind(it, host.selfId, if (bare) p.text else fg, onAccent = out && !bare) }

        bindMedia(m, out)
        bindBody(m, fg, link, st.selectable)
        bindChips(m, out && !bare)

        val locale = localeOf(context)
        val metaColor = if (bare) p.muted else withAlpha(fg, 0.7f)
        time.text = listOfNotNull(context.getString(R.string.chat_edited).takeIf { m.editedAt != null }, formatTimeOfDay(m.createdAt, locale)).joinToString(" · ")
        time.setTextColor(metaColor)
        lock.visible = type == "SECRET"
        tint(lock, metaColor)
        ticks.visible = mine && type != "SELF" && !post
        ticks.setImageResource(if (m.isReadByAll || m.readCount > 0) R.drawable.ic_done_all else R.drawable.ic_check)
        tint(ticks, if (m.isReadByAll && bare) p.accent else if (m.isReadByAll) fg else metaColor)
        ticks.contentDescription = context.getString(if (m.isReadByAll) R.string.chat_tick_read else R.string.chat_tick_delivered)

        bindComments(m, post, p.link, p.line)

        check.visible = host.selecting
        if (host.selecting) {
            check.background = if (st.selected) ru.spiritus.android.ui.kit.oval(p.accent) else roundRect(Color.TRANSPARENT, 11f.dp, p.muted, 2.dp)
            check.imageAlpha = if (st.selected) 255 else 0
            tint(check, p.onAccent)
        }
        tint(arrow, p.accent)
    }

    private fun tint(v: ImageView, c: Int) { v.imageTintList = android.content.res.ColorStateList.valueOf(c) }

    private fun bindBody(m: MessageResponse, fg: Int, link: Int, selectable: Boolean) {
        val participants = if (host.chat?.type == "GROUP" || host.chat?.type == "CHANNEL") host.chat?.participants.orEmpty() else emptyList()
        body.onHashtag = host.onHashtag?.takeIf { host.chat?.type == "SELF" || host.chat?.type == "CHANNEL" }
        when {
            m.isUnsupported -> {
                body.visible = true
                body.bind(context.getString(R.string.chat_unsupported_message), emptyList(), withAlpha(fg, 0.8f), link, false)
                body.setTypeface(null, Typeface.ITALIC)
            }
            m.nonce != null && host.secretKey == null -> {
                body.visible = true
                body.bind(context.getString(R.string.secret_undecryptable), emptyList(), withAlpha(fg, 0.8f), link, false)
            }
            else -> {
                body.visible = !m.body.isNullOrBlank()
                body.setTypeface(null, Typeface.NORMAL)
                if (body.visible) body.bind(m.body!!, participants, fg, link, selectable)
            }
        }
    }

    private fun bindMedia(m: MessageResponse, out: Boolean) {
        val key = listOf(m.id, m.attachments.map { it.id }, host.secretKey?.let { System.identityHashCode(it) }, out, Theme.palette.dark, bubble.maxWidthPx, m.stickerId)
        if (key == mediaKey) return
        mediaKey = key
        media.removeAllViews()
        media.visible = m.attachments.isNotEmpty() || m.stickerId != null
        if (!media.visible) return
        val sk = host.secretKey
        val width = minOf(bubble.maxWidthPx - bubble.paddingLeft - bubble.paddingRight, if (host.rowWidth > 600.dp) 440.dp else 340.dp)
        val images = m.attachments.filter { it.isImage && !it.isSticker }
        fun gap(v: View) { (v.layoutParams as LinearLayout.LayoutParams).bottomMargin = 6.dp }
        if (images.size > 1) gap(media.add(PhotoGrid(context, images, sk, host.scope, { a -> tapOr { host.onImage(m, a) } }, { longPress() }), width, WRAP).apply { clipRound(8f.dp) })
        if (m.attachments.isEmpty() && m.stickerId != null) media.add(StickerView(context, host.vm, host.scope), 170.dp, 170.dp).placeholder()
        for (a in m.attachments) when {
            a.isSticker -> media.add(StickerView(context, host.vm, host.scope), 170.dp, 170.dp).apply {
                bind(a)
                contentDescription = context.getString(R.string.chat_preview_sticker)
                setOnClickListener { if (failed) retryLoad() else tapOr { host.onSticker(a) } }
                setOnLongClickListener { longPress(); true }
            }
            a.isImage -> if (images.size == 1) gap(media.add(PhotoView(context, crop = false), width, WRAP).apply {
                clipRound(12f.dp)
                contentDescription = context.getString(R.string.reply_kind_photo)
                bind(a, sk, host.scope, { tapOr { host.onImage(m, a) } }, { longPress() })
            })
            a.isAudio -> gap(media.add(VoiceView(context, host.player, host.screen), WRAP, WRAP).apply { bind(a, sk, out) })
            a.isVideo -> gap(media.add(VideoAttachmentView(context, host.vm, host.scope, a, sk, { host.player.pause() }, { longPress() }), if (a.kind == "VIDEO_MESSAGE") WRAP else width, WRAP))
            else -> gap(media.add(FileView(context, host, a, sk, out) { longPress() }, minOf(width, 270.dp), WRAP))
        }
    }

    /** В режиме выбора тап по вложению выбирает сообщение. */
    private fun tapOr(block: () -> Unit) { if (host.selecting) msg?.let { host.onTap(it) } else block() }

    private fun bindChips(m: MessageResponse, onAccent: Boolean) {
        chips.visible = m.reactions.isNotEmpty()
        chips.removeAllViews()
        val p = Theme.palette
        val fg = if (onAccent) p.onBubbleOut else p.text
        for (r: ReactionCount in m.reactions) {
            val chip = TextView(context).apply {
                includeFontPadding = false
                text = if (r.count > 1 || !r.mine) "${r.emoji} ${r.count}" else r.emoji
                textSize = 13f
                setTextColor(fg)
                gravity = Gravity.CENTER
                minHeight = 28.dp
                pad(9.dp, 0)
                background = roundRect(withAlpha(fg, 0.10f), 14f.dp, if (r.mine) (if (onAccent) p.onBubbleOut else p.accent) else 0, if (r.mine) 1.dp else 0)
                setOnClickListener { tapOr { host.onReact(m, r.emoji) } }
                setOnLongClickListener { host.onReactionUsers(m); true }
            }
            chips.addView(chip, MarginLayoutParams(WRAP, 28.dp).apply { marginEnd = 6.dp; bottomMargin = 4.dp })
        }
    }

    private fun bindComments(m: MessageResponse, post: Boolean, link: Int, line: Int) {
        comments.visible = post && host.onComments != null
        if (!comments.visible) return
        val res = resources
        val count = if (m.commentCount == 0L) context.getString(R.string.chat_add_comment)
        else res.getQuantityString(R.plurals.redesign_comments, m.commentCount.toInt(), m.commentCount.toInt())
        val fresh = if (m.unreadCommentCount > 0) " · " + res.getQuantityString(R.plurals.redesign_comments_new, m.unreadCommentCount.toInt(), m.unreadCommentCount.toInt()) else ""
        comments.text = "$count$fresh"
        comments.setTextColor(link)
        comments.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, context.getDrawable(R.drawable.ic_chevron_right)?.mutate()?.apply { setTint(link) }, null)
        (comments.layoutParams as LinearLayout.LayoutParams).topMargin = 8.dp
        bubble.topLineAbove = comments
        bubble.lineColor = line
    }

    // ---------- Жесты ----------

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private var armed = false

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onLongPress(e: MotionEvent) { if (!swiping) longPress() }
        override fun onSingleTapUp(e: MotionEvent): Boolean { if (host.selecting) msg?.let { host.onTap(it) }; return true }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { if (!host.selecting) msg?.let { host.onTap(it) }; return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { if (!host.selecting) msg?.let { host.onDouble(it) }; return true }
    })

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiping = false }
            MotionEvent.ACTION_MOVE -> if (startsSwipe(e)) { beginSwipe(); return true }
        }
        return false
    }

    private fun startsSwipe(e: MotionEvent): Boolean {
        val m = msg ?: return false
        val dx = e.x - downX
        return !swiping && !host.selecting && dx < -slop * 1.5f && abs(dx) > abs(e.y - downY) * 1.5f && host.canReply(m)
    }

    private fun beginSwipe() { swiping = true; armed = false; parent.requestDisallowInterceptTouchEvent(true) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.x; downY = e.y; swiping = false }
        if (!swiping && e.actionMasked == MotionEvent.ACTION_MOVE && startsSwipe(e)) {
            beginSwipe()
            taps.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL })
        }
        if (!swiping) return taps.onTouchEvent(e) || true
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = (e.x - downX).coerceIn(-96f.dp, 0f)
                bubble.translationX = dx
                arrow.alpha = (-dx / 64f.dp).coerceIn(0f, 1f)
                val now = dx <= -64f.dp
                if (now && !armed) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                armed = now
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val fire = armed && e.actionMasked == MotionEvent.ACTION_UP
                swiping = false
                bubble.animate().translationX(0f).setDuration(150).start()
                arrow.animate().alpha(0f).setDuration(150).start()
                if (fire) msg?.let { host.onSwipeReply(it) }
            }
        }
        return true
    }
}

/** Вертикальный пузырь с пределом ширины и линией над кнопкой комментариев. */
class MaxWidthColumn(context: Context) : LinearLayout(context) {
    var maxWidthPx = Int.MAX_VALUE
    var topLineAbove: View? = null
    var lineColor = 0
    private val paint = Paint()

    init { orientation = VERTICAL; setWillNotDraw(false) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val avail = MeasureSpec.getSize(widthMeasureSpec)
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val w = minOf(avail, maxWidthPx)
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, if (mode == MeasureSpec.EXACTLY) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST), heightMeasureSpec)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val v = topLineAbove?.takeIf { it.visible } ?: return
        paint.color = lineColor
        canvas.drawRect(0f, v.top.toFloat(), width.toFloat(), v.top + 1f, paint)
    }
}

/** Цитата ответа (#8): полоска цвета автора, имя, одна строка текста. */
class QuoteView(context: Context) : LinearLayout(context) {
    private val stripe = add(View(context), 3.dp, MATCH)
    private lateinit var name: TextView
    private lateinit var line: TextView

    init {
        vbox(0, WRAP) {
            weight = 1f
            pad(8.dp, 5.dp)
            name = text("", Type.Chip) { singleLine() }
            line = text("", Type.Subtitle) { singleLine(); margins(top = 2.dp) }
        }
    }

    fun bind(r: ReplyPreview, selfId: String?, fg: Int, onAccent: Boolean) {
        val c = if (onAccent) fg else authorColor(r.senderId, Theme.palette.dark)
        background = roundRect(withAlpha(c, 0.12f), 6f.dp)
        stripe.setBackgroundColor(c)
        name.text = if (r.senderId == selfId) context.getString(R.string.reply_you) else r.senderDisplayName ?: context.getString(R.string.common_username)
        name.setTextColor(c)
        line.text = replySnippet(context, r)
        line.setTextColor(fg)
    }
}

/** Документ: значок, имя, размер; тап — скачать и открыть, во время загрузки — прогресс с паузой. */
@SuppressLint("ViewConstructor")
class FileView(context: Context, private val host: RowHost, private val att: AttachmentResponse, private val key: ByteArray?, mine: Boolean, onLong: () -> Unit) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        val p = Theme.palette
        val fg = if (mine) p.onBubbleOut else p.onBubbleIn
        hbox(MATCH, WRAP) {
            add(ImageView(context).apply {
                setImageResource(R.drawable.ic_file)
                scaleType = ImageView.ScaleType.CENTER
                imageTintList = android.content.res.ColorStateList.valueOf(fg)
                background = roundRect(withAlpha(fg, 0.12f), 12f.dp)
            }, 44.dp, 44.dp)
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 10.dp)
                text(att.fileName, Type.Strong) { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE; setTextColor(fg) }
                text(formatFileSize(att.sizeBytes), Type.Caption) { setTextColor(withAlpha(fg, 0.7f)); margins(top = 3.dp) }
            }
        }
        val bar = add(DownloadBar(context, att.id, host.scope, white = mine) { s -> post { (getChildAt(1))?.visible = s != null } }, MATCH, WRAP) { margins(top = 6.dp) }
        bar.visible = false
        setOnClickListener { if (host.selecting) return@setOnClickListener; downloadAndOpen(context, host.vm, att, key) }
        setOnLongClickListener { onLong(); true }
        // #24: документы кэшируются сами, если разрешает автозагрузка.
        host.scope.launch {
            val allowed = host.vm.settings.autoDownload.first().allows(MediaKind.FILE, att.sizeBytes, NetworkInfo.isWifi(context))
            if (allowed && !withContext(Dispatchers.IO) { isAttachmentCached(context, att.id) } && isAttachedToWindow) startDownload(context, host.vm, att, key) {}
        }
    }
}
