package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.core.RichKind
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.clickableBorderless
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.withAlpha

/** Действия поля ввода — их выполняет экран чата. */
interface ComposerActions {
    fun onTogglePanel()
    fun onAttach()
    /** #692: кнопка «/» — подсказки команд ботов. */
    fun onCommands() {}
    fun onBotKeyboard() {}
    fun onSend()
    /** #28: долгое нажатие «Отправить» — отложенная отправка (в SECRET-чате ничего не делает). */
    fun onSendLater() {}
    fun onCancelReply()
    fun onReplyClick()
    fun onRecordStart(mode: String): Boolean
    fun onRecordEnd(mode: String, started: Boolean, cancelled: Boolean, locked: Boolean, heldMs: Long)
    fun onRecordZones(cancelled: Boolean, locked: Boolean)
    fun onVoiceAskDiscard()
}

/**
 * Поле ввода чата по макету #253 (§2.2 п.5): фон строки — фон ленты, «таблетка» 48 dp
 * (эмодзи и стикеры · текст · скрепка) и круглая кнопка 48 dp фирменного цвета: микрофон/кружок,
 * а с текстом — «Отправить». Над полем — ответ (#8) и подсказки; во время записи голосового
 * строку заменяют панели записи/предпрослушивания.
 */
@SuppressLint("ViewConstructor")
class ComposerView(context: Context, val input: RichInput, private val actions: ComposerActions) : LinearLayout(context) {
    val extras = LinearLayout(context).apply { orientation = VERTICAL }
    private val replyBar = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val replyTitle: TextView = context.textView(null, Type.CaptionBold).apply { singleLine() }
    private val replyText: TextView = context.textView(null, Type.Preview).apply { singleLine() }
    private val editIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_edit); scaleType = ImageView.ScaleType.CENTER_INSIDE; visibility = View.GONE
        themed { p -> imageTintList = android.content.res.ColorStateList.valueOf(p.link) }
    }
    private var replyStripe: View? = null
    private val counter: TextView = context.textView(null, Type.Caption)
    private val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.BOTTOM }
    private val pill = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.BOTTOM }
    private val emoji = ImageView(context)
    private val attach = ImageView(context)
    /** #692: «/» — команды ботов чата; скрыта, пока команд нет. */
    private val commands: TextView = context.textView("/", Type.Toolbar).apply {
        gravity = Gravity.CENTER; visibility = View.GONE
        contentDescription = context.getString(R.string.bot_commands_button)
        themed { p -> setTextColor(p.muted) }
    }
    /** #708: переключатель клавиатуры бота ↔ системной; виден, пока у бота активна reply-клавиатура. */
    private val botKb = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER; visibility = View.GONE
        setImageResource(R.drawable.ic_bot_keyboard)
        contentDescription = context.getString(R.string.bot_keyboard_button)
        themed { p -> imageTintList = android.content.res.ColorStateList.valueOf(p.muted) }
    }
    val button = RecordButton(context, actions)
    private val voicePanel = VoicePanel(context, actions)
    /** #390: поле ввода и панель записи — в одной ячейке строки (панель поверх поля), высота строки не меняется. */
    private val inputCell = android.widget.FrameLayout(context)

    init {
        orientation = VERTICAL
        themed { p -> setBackgroundColor(p.chatBg) }
        addView(extras, LayoutParams(MATCH, WRAP))
        // Ответ на сообщение (#8): полоска, «Ответ: Имя», первая строка; ✕ — отмена.
        replyBar.setPadding(16.dp, 6.dp, 4.dp, 0)
        val stripe = View(context)
        replyBar.addView(stripe, LayoutParams(3.dp, 34.dp))
        // #288: в режиме правки вместо полоски — карандаш.
        replyBar.addView(editIcon, LayoutParams(24.dp, 24.dp).apply { marginStart = 2.dp })
        replyStripe = stripe
        val col = LinearLayout(context).apply { orientation = VERTICAL; setPadding(10.dp, 0, 8.dp, 0) }
        col.addView(replyTitle); col.addView(replyText)
        replyBar.addView(col, LayoutParams(0, WRAP, 1f))
        val close = ImageView(context).apply {
            setImageResource(R.drawable.ic_close); scaleType = ImageView.ScaleType.CENTER
            themed { p -> imageTintList = android.content.res.ColorStateList.valueOf(p.muted) }
            contentDescription = context.getString(R.string.common_cancel)
            clickableBorderless { actions.onCancelReply() }
        }
        replyBar.addView(close, LayoutParams(44.dp, 44.dp))
        replyBar.setOnClickListener { actions.onReplyClick() }
        replyBar.visibility = View.GONE
        addView(replyBar, LayoutParams(MATCH, WRAP))
        counter.setPadding(20.dp, 2.dp, 20.dp, 0)
        counter.visibility = View.GONE
        addView(counter, LayoutParams(MATCH, WRAP))

        row.setPadding(8.dp, 8.dp, 8.dp, 8.dp)
        addView(row, LayoutParams(MATCH, WRAP))
        row.addView(inputCell, LayoutParams(0, WRAP, 1f))
        inputCell.addView(pill, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
        emoji.scaleType = ImageView.ScaleType.CENTER
        emoji.contentDescription = context.getString(R.string.redesign_emoji_stickers)
        emoji.clickableBorderless { actions.onTogglePanel() }
        pill.addView(emoji, LayoutParams(46.dp, 48.dp))
        input.view.hint = context.getString(R.string.chat_message_hint)
        pill.addView(input.view, LayoutParams(0, WRAP, 1f))
        attach.setImageResource(R.drawable.ic_attach)
        attach.scaleType = ImageView.ScaleType.CENTER
        attach.contentDescription = context.getString(R.string.chat_attach)
        attach.clickableBorderless { actions.onAttach() }
        commands.clickableBorderless { actions.onCommands() }
        pill.addView(commands, LayoutParams(40.dp, 48.dp))
        botKb.clickableBorderless { actions.onBotKeyboard() }
        pill.addView(botKb, LayoutParams(40.dp, 48.dp))
        pill.addView(attach, LayoutParams(46.dp, 48.dp))
        row.addView(button, LayoutParams(48.dp, 48.dp).apply { marginStart = 8.dp })
        voicePanel.visibility = View.GONE
        voicePanel.isClickable = true // касания не проходят к полю под панелью
        inputCell.addView(voicePanel, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))

        input.view.formatItems = listOf(
            FormatItem(RichKind.BOLD, context.getString(R.string.fmt_bold)),
            FormatItem(RichKind.ITALIC, context.getString(R.string.fmt_italic)),
            FormatItem(RichKind.UNDERLINE, context.getString(R.string.fmt_underline)),
            FormatItem(RichKind.STRIKE, context.getString(R.string.fmt_strike)),
            FormatItem(RichKind.CODE, context.getString(R.string.fmt_mono)),
            FormatItem(RichKind.PRE, context.getString(R.string.fmt_code)),
            FormatItem(RichKind.SPOILER, context.getString(R.string.fmt_spoiler)),
            FormatItem(RichKind.QUOTE, context.getString(R.string.fmt_quote)),
            FormatItem(RichKind.LINK, context.getString(R.string.fmt_link)),
            FormatItem(null, context.getString(R.string.fmt_clear)),
        )
        themed { p ->
            pill.background = roundRect(p.field, 24f.dp)
            emoji.imageTintList = android.content.res.ColorStateList.valueOf(p.muted)
            attach.imageTintList = android.content.res.ColorStateList.valueOf(p.muted)
            stripe.background = roundRect(p.brand, 2f.dp)
            replyTitle.setTextColor(p.link)
            counter.setTextColor(p.muted)
            input.restyle()
        }
        setPanelOpen(false)
    }

    /** #708: кнопка клавиатуры бота; [showingBot] — клавиатура бота открыта (иконка «системная клавиатура»). */
    fun setBotKeyboardButton(visible: Boolean, showingBot: Boolean) {
        botKb.visibility = if (visible) View.VISIBLE else View.GONE
        botKb.setImageResource(if (showingBot) R.drawable.ic_keyboard else R.drawable.ic_bot_keyboard)
    }

    fun setCommandsVisible(v: Boolean) { commands.visibility = if (v) View.VISIBLE else View.GONE }

    fun setPanelOpen(open: Boolean) {
        emoji.setImageResource(if (open) R.drawable.ic_keyboard else R.drawable.ic_emoji)
    }

    fun setReply(target: MessageResponse?, title: String, snippet: String, editing: Boolean = false) {
        replyBar.visibility = if (target != null) View.VISIBLE else View.GONE
        editIcon.visibility = if (editing) View.VISIBLE else View.GONE
        replyStripe?.visibility = if (editing) View.GONE else View.VISIBLE
        button.editing = editing
        replyTitle.text = title
        replyText.text = snippet
    }

    fun setCounter(text: String?) {
        counter.visibility = if (text != null) View.VISIBLE else View.GONE
        counter.text = text
    }

    /** Без права писать (канал без прав) — плашка вместо поля. */
    fun setReadOnly(readOnly: Boolean, text: String) {
        row.visibility = if (readOnly) View.GONE else View.VISIBLE
        if (readOnly) setCounter(text) else setCounter(null)
    }

    fun setHint(hint: String) { input.view.hint = hint }

    /** Запись голосового: заменить строку ввода панелью записи / предпрослушивания. */
    fun renderVoice(voice: VoiceRecorder, sending: Boolean, cancelled: Boolean) {
        val panel = voice.state == "locked" || voice.state == "preview" || voice.state == "holding"
        voicePanel.visibility = if (panel) View.VISIBLE else View.GONE
        // #390: поле остаётся видимым под непрозрачной панелью (GONE/INVISIBLE сняли бы фокус и закрыли клавиатуру) —
        // строка не меняет высоту; кнопка записи на месте, пока палец её держит, и прячется только в «замке»/
        // предпрослушивании (там своя «Отправить»).
        pill.visibility = View.VISIBLE
        button.visibility = if (voice.state == "locked" || voice.state == "preview") View.GONE else View.VISIBLE
        if (panel) voicePanel.render(voice, sending, cancelled)
    }

    fun setSendMode(canSend: Boolean, sending: Boolean, recordMode: String) = button.setMode(canSend, sending, recordMode)
}

/**
 * Кнопка микрофона/отправки: с текстом — тап отправляет; без текста — удержание пишет голосовое
 * или кружок, свайп влево — отмена, вверх — замок, короткий тап — смена голос ⇄ кружок (решает экран).
 */
@SuppressLint("ViewConstructor")
class RecordButton(context: Context, private val actions: ComposerActions) : FrameLayout(context) {
    companion object {
        /** #390: свайп вверх до замка и влево до отмены, dp. */
        const val LOCK_DISTANCE = 64
        const val CANCEL_DISTANCE = 100
    }
    private val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }
    private val progress = ProgressBar(context).apply { isIndeterminate = true; visibility = View.GONE }
    private var canSend = false
    private var sending = false
    private var mode = "voice"
    private var downX = 0f; private var downY = 0f; private var downTime = 0L
    private var started = false; private var modeAtStart = "voice"
    private var cancelled = false; private var locked = false
    private var sendLongFired = false
    /** #288: режим правки — кнопка «Сохранить» (галочка) вместо отправки/микрофона. */
    var editing = false
        set(v) { if (field != v) { field = v; render() } }
    var holding = false
        set(v) { field = v; animate().scaleX(if (v) 1.35f else 1f).scaleY(if (v) 1.35f else 1f).setDuration(120).start() }

    init {
        addView(icon, LayoutParams(MATCH, MATCH))
        addView(progress, LayoutParams(24.dp, 24.dp, Gravity.CENTER))
        themed { p ->
            background = oval(p.brand)
            icon.imageTintList = android.content.res.ColorStateList.valueOf(p.onBrand)
            progress.indeterminateTintList = android.content.res.ColorStateList.valueOf(p.onBrand)
        }
        render()
    }

    fun setMode(canSend: Boolean, sending: Boolean, recordMode: String) {
        this.canSend = canSend; this.sending = sending; this.mode = recordMode
        render()
    }

    private fun render() {
        icon.setImageResource(when { editing -> R.drawable.ic_check; canSend -> R.drawable.ic_send; mode == "video" -> R.drawable.ic_video_note; else -> R.drawable.ic_mic })
        icon.visibility = if (sending && canSend) View.INVISIBLE else View.VISIBLE
        progress.visibility = if (sending && canSend) View.VISIBLE else View.GONE
        contentDescription = context.getString(when { editing -> R.string.common_save; canSend -> R.string.common_send; mode == "video" -> R.string.record_hold_video_hint; else -> R.string.chat_record_voice })
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (canSend) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sendLongFired = false; downTime = System.currentTimeMillis() }
                MotionEvent.ACTION_UP -> if (!sending && !sendLongFired) {
                    // #28: долгое нажатие (не правка) — «Отправить позже»
                    if (!editing && System.currentTimeMillis() - downTime >= ViewConfiguration.getLongPressTimeout()) {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        sendLongFired = true
                        actions.onSendLater()
                    } else { performClick(); actions.onSend() }
                }
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.rawX; downY = e.rawY; downTime = System.currentTimeMillis()
                modeAtStart = mode
                cancelled = false; locked = false
                started = actions.onRecordStart(modeAtStart)
                if (started) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX; val dy = e.rawY - downY
                // #390: замок «липкий» и ближе (раньше 100 dp и сбрасывался, если палец чуть съезжал обратно)
                if (!locked) {
                    val c = dx < -CANCEL_DISTANCE.dp && -dy < LOCK_DISTANCE.dp
                    val l = !c && -dy >= LOCK_DISTANCE.dp
                    if (l) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    cancelled = c; locked = l
                }
                actions.onRecordZones(cancelled, locked)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val held = System.currentTimeMillis() - downTime
                actions.onRecordZones(false, false)
                // #390: перехват касания родителем после замка не отменяет запись
                val cancel = !locked && (cancelled || e.actionMasked == MotionEvent.ACTION_CANCEL)
                actions.onRecordEnd(modeAtStart, started, cancel, locked, held)
            }
        }
        return true
    }
}

/** #390: цвет поля без прозрачности — панель записи лежит поверх поля ввода и не должна его просвечивать. */
private fun solidField(p: ru.spiritus.android.ui.kit.Palette): Int =
    androidx.core.graphics.ColorUtils.compositeColors(p.field, p.chatBg)

/** Панели голосового: удержание (таймер, волна, подсказка), замок (пауза/отправка), предпрослушивание с обрезкой. */
@SuppressLint("ViewConstructor")
class VoicePanel(context: Context, private val actions: ComposerActions) : LinearLayout(context) {
    private val discard = ImageView(context)
    private val pause = ImageView(context)
    private val dot = View(context)
    private val time: TextView = context.textView(null, Type.RowTitle)
    private val wave = WaveformView(context)
    private val trim = TrimWaveformView(context)
    private val hint: TextView = context.textView(null, Type.Preview)
    private val send = ImageView(context)
    private var voice: VoiceRecorder? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(4.dp, 0, 0, 0)
        minimumHeight = 48.dp
        for ((v, ic) in listOf(discard to R.drawable.ic_trash, pause to R.drawable.ic_pause, send to R.drawable.ic_send)) {
            v.setImageResource(ic); v.scaleType = ImageView.ScaleType.CENTER
        }
        discard.contentDescription = context.getString(R.string.chat_cancel_voice)
        send.contentDescription = context.getString(R.string.chat_send_voice)
        discard.clickableBorderless { val v = voice ?: return@clickableBorderless; if (v.state == "preview") v.discard() else actions.onVoiceAskDiscard() }
        pause.clickableBorderless { val v = voice ?: return@clickableBorderless; if (v.state == "preview") v.togglePreviewPlay() else v.togglePause() }
        send.setOnClickListener { val v = voice ?: return@setOnClickListener; when { v.state == "preview" -> v.sendPreview(); v.paused -> v.enterPreview(); else -> v.finishSend() } }
        addView(discard, LayoutParams(44.dp, 44.dp))
        addView(pause, LayoutParams(44.dp, 44.dp))
        addView(dot, LayoutParams(10.dp, 10.dp).apply { marginStart = 6.dp })
        addView(time, LayoutParams(WRAP, WRAP).apply { marginStart = 8.dp })
        addView(wave, LayoutParams(0, 28.dp, 1f).apply { marginStart = 10.dp; marginEnd = 10.dp })
        addView(trim, LayoutParams(0, 44.dp, 1f).apply { marginStart = 6.dp; marginEnd = 6.dp })
        addView(hint, LayoutParams(WRAP, WRAP).apply { marginEnd = 8.dp })
        addView(send, LayoutParams(48.dp, 48.dp))
    }

    fun render(v: VoiceRecorder, sending: Boolean, cancelled: Boolean) {
        voice = v
        val p = Theme.palette
        val holding = v.state == "holding"
        val preview = v.state == "preview"
        background = roundRect(if (holding && cancelled) androidx.core.graphics.ColorUtils.compositeColors(withAlpha(p.danger, 0.15f), solidField(p)) else solidField(p), 24f.dp)
        discard.visibility = if (holding) View.GONE else View.VISIBLE
        pause.visibility = if (holding) View.GONE else View.VISIBLE
        send.visibility = if (holding) View.GONE else View.VISIBLE
        hint.visibility = if (holding) View.VISIBLE else View.GONE
        wave.visibility = if (preview) View.GONE else View.VISIBLE
        trim.visibility = if (preview) View.VISIBLE else View.GONE
        dot.visibility = if (!preview && !v.paused) View.VISIBLE else View.GONE
        dot.background = oval(p.danger)
        for (iv in listOf(discard, pause)) iv.imageTintList = android.content.res.ColorStateList.valueOf(p.muted)
        send.background = oval(p.brand)
        send.imageTintList = android.content.res.ColorStateList.valueOf(p.onBrand)
        send.alpha = if (sending) 0.5f else 1f
        send.isEnabled = !sending
        pause.setImageResource(if (preview) (if (v.previewPlaying) R.drawable.ic_pause else R.drawable.ic_play) else if (v.paused) R.drawable.ic_play else R.drawable.ic_pause)
        hint.text = context.getString(if (cancelled) R.string.record_swipe_cancel else R.string.record_swipe_lock)
        hint.setTextColor(if (cancelled) p.danger else p.muted)
        time.setTextColor(if (preview) p.text else p.danger)
        if (preview) {
            val total = (v.sec * 1000).coerceAtLeast(1)
            time.text = formatDuration((((v.trimEnd * total).toInt() - (v.trimStart * total).toInt()) / 1000).coerceAtLeast(0).takeIf { it > 0 } ?: 0)
                .ifEmpty { "0:00" }
            trim.levels = v.levels
            trim.start = v.trimStart; trim.end = v.trimEnd
            trim.onChange = { s, e -> v.trimStart = s; v.trimEnd = e }
            trim.color = p.accent
        } else {
            time.text = formatDuration(v.sec).ifEmpty { "0:00" } + if (v.paused) " ❚❚" else ""
            wave.levels = v.levels.takeLast(60)
            wave.progress = if (v.paused) 0f else 1f
            wave.active = p.danger
            wave.inactive = if (v.paused) withAlpha(p.muted, 0.4f) else p.danger
        }
    }

    private fun ru.spiritus.android.ui.kit.Palette.bar(): Int = surf
}

/** Волна с ручками обрезки (#14/голосовое): затемнение вне диапазона, ручки перетаскиваются. */
class TrimWaveformView(context: Context) : View(context) {
    var levels: List<Float> = emptyList(); set(v) { field = v; invalidate() }
    var start = 0f; set(v) { field = v; invalidate() }
    var end = 1f; set(v) { field = v; invalidate() }
    var color = 0
    var onChange: ((Float, Float) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var dragging = 0

    override fun onDraw(canvas: Canvas) {
        val pad = 14f.dp
        val w = width - pad * 2
        val lv = levels.ifEmpty { ru.spiritus.android.ui.WaveformCodec.placeholder("trim") }
        val bar = 3f.dp; val space = 2f.dp
        val count = ((w + space) / (bar + space)).toInt().coerceAtLeast(1)
        paint.color = color
        for (i in 0 until count) {
            val l = lv[(i * lv.size / count).coerceIn(0, lv.lastIndex)].coerceIn(0.08f, 1f)
            val h = (height - 12f.dp) * l
            val x = pad + i * (bar + space)
            rect.set(x, (height - h) / 2f, x + bar, (height + h) / 2f)
            canvas.drawRoundRect(rect, bar / 2, bar / 2, paint)
        }
        paint.color = 0x66000000
        canvas.drawRect(0f, 0f, pad + w * start, height.toFloat(), paint)
        canvas.drawRect(pad + w * end, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = color
        for (f in listOf(start, end)) {
            val x = pad + w * f
            rect.set(x - 3f.dp, 0f, x + 3f.dp, height.toFloat())
            canvas.drawRoundRect(rect, 3f.dp, 3f.dp, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val pad = 14f.dp
        val w = (width - pad * 2).coerceAtLeast(1f)
        val f = ((e.x - pad) / w).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); dragging = if (kotlin.math.abs(f - start) < kotlin.math.abs(f - end)) 1 else 2 }
            MotionEvent.ACTION_MOVE -> {
                if (dragging == 1) start = f.coerceIn(0f, end - 0.03f) else end = f.coerceIn(start + 0.03f, 1f)
                onChange?.invoke(start, end)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = 0
        }
        return true
    }
}

