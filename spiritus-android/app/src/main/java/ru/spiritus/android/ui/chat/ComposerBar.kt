package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/**
 * Поле ввода (макет §2.3): «таблетка» с эмодзи слева и кнопками справа, рядом круглая кнопка —
 * «Отправить», когда есть текст, иначе запись ([record]). Под полем — панель эмодзи/стикеров/GIF.
 */
@SuppressLint("ViewConstructor")
class ComposerBar(
    private val screen: AppScreen, hint: CharSequence,
    /** Кнопка записи; null — всегда «Отправить» (комментарии). */
    private val record: View? = null,
    onAttach: (() -> Unit)? = null,
    /** Кнопка «Стикеры» (планшет). */
    onStickers: (() -> Unit)? = null,
    onSticker: ((ru.spiritus.android.data.StickerResponse) -> Unit)? = null,
    private val onSend: () -> Unit,
) : LinearLayout(screen.context) {
    val field = RichEditText(context)
    private val pill: LinearLayout
    /** Место поля ввода: сюда же ложится панель записи голосового. */
    val slot = FrameLayout(context)
    private val emoji: ImageView
    private val send: ImageView
    private var panel: View? = null
    private val makePanel: () -> View = { MessagePanel(screen, { e -> field.insert(e) }, onSticker ?: { }) }
    var onEdited: () -> Unit = {}
    var sending = false
        set(v) { field = v; renderAction() }
    /** Идёт запись: вместо поля видна панель записи, кнопка записи остаётся на месте. */
    var recording = false
        set(v) { field = v; pill.visibility = if (v) View.INVISIBLE else View.VISIBLE; renderAction() }
    /** В замке и предпрослушивании справа «Отправить», хотя поле пустое. */
    var forceSend = false
        set(v) { field = v; renderAction() }

    init {
        orientation = VERTICAL
        val row = hbox(MATCH, WRAP) {
            pad(8.dp, 6.dp, 8.dp, 8.dp)
            gravity = Gravity.BOTTOM
        }
        pill = LinearLayout(context).apply {
            gravity = Gravity.BOTTOM
            minimumHeight = 48.dp
            themed { p -> background = roundRect(p.bg, 24f.dp) }
        }
        emoji = pill.iconButton(R.drawable.ic_emoji, context.getString(R.string.emoji_picker)) { togglePanel() }
        pill.add(field, 0, WRAP) { weight = 1f }
        if (onStickers != null) pill.iconButton(R.drawable.ic_sticker, context.getString(R.string.stickers_title)) { closePanel(); onStickers() }
        if (onAttach != null) pill.iconButton(R.drawable.ic_attach, context.getString(R.string.chat_attach)) { closePanel(); hideKeyboard(field); onAttach() }
        slot.addView(pill, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        row.add(slot, 0, WRAP) { weight = 1f }
        val actions = FrameLayout(context)
        send = ImageView(context).apply {
            setImageResource(R.drawable.ic_send)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.common_send)
            themed { p -> background = oval(p.brand); imageTintList = android.content.res.ColorStateList.valueOf(p.onBrand) }
            setOnClickListener { if (!sending) onSend() }
        }
        actions.addView(send, FrameLayout.LayoutParams(48.dp, 48.dp))
        if (record != null) {
            actions.addView(record, FrameLayout.LayoutParams(48.dp, 48.dp))
            // Кнопка увеличивается под пальцем — не обрезать.
            for (v in listOf(this, row, actions)) { v.clipChildren = false; v.clipToPadding = false }
        }
        row.add(actions, 48.dp, 48.dp) { margins(start = 8.dp) }
        field.hint = hint
        field.themed { p -> field.applyStyle(composerStyle(context, p)) }
        field.onEdited = { renderAction(); onEdited() }
        field.setOnFocusChangeListener { _, has -> if (has) closePanel() }
        field.setOnClickListener { closePanel() }
        field.askLinks(screen.app.overlays)
        renderAction()
    }

    val isPanelOpen: Boolean get() = panel?.parent != null

    private fun renderAction() {
        val canSend = record == null || forceSend || (!recording && field.plain.isNotBlank())
        send.visible = canSend
        send.alpha = if (sending || (record == null && field.plain.isBlank())) 0.5f else 1f
        record?.visibility = if (canSend) View.INVISIBLE else View.VISIBLE
    }

    private fun togglePanel() {
        if (isPanelOpen) { closePanel(); showKeyboard(field); return }
        hideKeyboard(field)
        field.clearFocus()
        val p = panel ?: makePanel().also { panel = it }
        add(p, MATCH, 340.dp)
        Theme.apply(p)
        emoji.setImageResource(R.drawable.ic_keyboard)
    }

    /** true — панель была открыта. */
    fun closePanel(): Boolean {
        if (!isPanelOpen) return false
        removeView(panel)
        emoji.setImageResource(R.drawable.ic_emoji)
        return true
    }
}
