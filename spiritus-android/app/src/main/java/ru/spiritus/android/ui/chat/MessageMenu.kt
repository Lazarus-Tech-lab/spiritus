package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionUserResponse
import ru.spiritus.android.data.ReaderInfoResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatFullDateTime
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.menuRow
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.ChipRow
import ru.spiritus.android.ui.widgets.FlowLayout
import ru.spiritus.android.ui.widgets.PersonRow
import ru.spiritus.android.ui.widgets.switchRow

/**
 * Меню сообщения (макет §2.5): затемнение, лента реакций с раскрытием, копия пузыря и карточка
 * действий. Всё вместе прокручивается, если не помещается на экран.
 */
@SuppressLint("ViewConstructor")
class MessageMenu(
    private val screen: AppScreen, private val row: MessageRow, private val mine: Boolean,
    /** Пусто — реакции недоступны. */
    private val reactions: List<String>, private val myReaction: String?,
    private val items: List<MenuItem>, private val onReact: (String) -> Unit,
) : Overlay(screen.context) {
    override val scrimStrong get() = true
    private val copy: Bitmap? = snapshot(row.bubble)

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    override fun buildContent(): View {
        val side = if (mine) Gravity.END else Gravity.START
        val col = context.vbox {
            sidePadding()
            gravity = Gravity.CENTER_VERTICAL or side
            if (reactions.isNotEmpty()) reactionStrip()
            copy?.let { b ->
                add(ImageView(context).apply { setImageBitmap(b); scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true }, b.width, b.height) { margins(0, 8.dp, 0, 8.dp) }
            }
            vbox(250.dp, WRAP) {
                pad(0, 6.dp)
                themed { p -> background = roundRect(p.bg, 16f.dp) }
                for (item in items) addView(menuRow(context, item, 46.dp, 20.dp, Type.Menu) { dismiss(); item.action() })
                setOnClickListener { }
            }
            setOnClickListener { dismiss() }
        }
        return ScrollView(context).apply {
            isFillViewport = true
            insetsPadding(top = true, bottom = true)
            addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        }
    }

    /** На телефоне меню прижато к краю, на планшете — встаёт у самого пузыря (лента занимает не весь экран). */
    private fun LinearLayout.sidePadding() {
        pad(16.dp)
        if (!screen.app.isTablet) return
        val at = IntArray(2)
        row.bubble.getLocationInWindow(at)
        val screenWidth = context.resources.displayMetrics.widthPixels
        val max = screenWidth - 334.dp - 16.dp
        if (mine) setPadding(16.dp, 16.dp, (screenWidth - at[0] - row.bubble.width).coerceIn(16.dp, max), 16.dp)
        else setPadding(at[0].coerceIn(16.dp, max), 16.dp, 16.dp, 16.dp)
    }

    private fun LinearLayout.reactionStrip() {
        val box = FlowLayout(context)
        box.pad(8.dp, 5.dp)
        box.themed { p -> background = roundRect(p.bg, 26f.dp) }
        box.setOnClickListener { }
        fun fill(open: Boolean) {
            box.removeAllViews()
            val p = Theme.palette
            for (e in if (open) reactions else reactions.take(7)) box.addView(TextView(context).apply {
                text = e
                textSize = 25f
                includeFontPadding = false
                gravity = Gravity.CENTER
                setTextColor(p.text)
                contentDescription = e
                background = rippleBg(if (e == myReaction) roundRect(p.soft, 21f.dp) else null, 21f.dp, p.ripple)
                setOnClickListener { dismiss(); onReact(e) }
            }, android.view.ViewGroup.MarginLayoutParams(40.dp, 42.dp))
            if (!open && reactions.size > 7) {
                val more = box.iconButton(R.drawable.ic_chevron_down, context.getString(R.string.redesign_all_reactions)) { fill(true) }
                more.layoutParams = android.view.ViewGroup.MarginLayoutParams(36.dp, 42.dp)
                Theme.apply(more)
            }
        }
        fill(false)
        // Семь реакций и кнопка раскрытия — ровно одна строка.
        add(box, minOf(334.dp, context.resources.displayMetrics.widthPixels - 32.dp), WRAP)
    }

    /** Копия пузыря; длинное сообщение — только верх. Аппаратные битмапы программным холстом не рисуются — тогда без копии. */
    private fun snapshot(v: View): Bitmap? = runCatching {
        val h = v.height.coerceAtMost((context.resources.displayMetrics.heightPixels * 0.35f).toInt())
        Bitmap.createBitmap(v.width, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }.getOrNull()
}

/** Кто поставил реакции (#59): вкладки «Все» и по эмодзи, тап по человеку — профиль. */
@SuppressLint("ViewConstructor")
class ReactionUsersSheet(private val screen: AppScreen, private val msg: MessageResponse) : Sheet(screen.context, screen.string(R.string.reactions_sheet_title)) {
    override fun buildBody(column: LinearLayout) {
        val vm = screen.vm
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.add(context.progress(), 40.dp, 40.dp) { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(0, 16.dp, 0, 16.dp) }
        column.addView(body)
        screen.launch {
            val users = try { vm.api.reactionUsers(msg.chatId, msg.id) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                body.message(apiErrorText(context, e)); return@launch
            }
            if (users.isEmpty()) { body.message(context.getString(R.string.reactions_empty)); return@launch }
            body.removeAllViews()
            val kinds = users.mapNotNull { it.emoji }.distinct()
            val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            fun show(list: List<ReactionUserResponse>) {
                rows.removeAllViews()
                for (u in list) rows.addView(PersonRow(context, 40, 56).apply {
                    val name = u.displayName?.ifBlank { null } ?: u.username ?: "?"
                    this.name.text = name
                    setSub(u.username?.let { "@$it" })
                    avatar.set(name, u.userId, u.avatarUrl?.let { vm.api.absoluteUrl(it) }, screen.scope)
                    trailing.addView(TextView(context).apply { text = u.emoji; textSize = 20f; pad(8.dp, 0) })
                    setOnClickListener { dismiss(); screen.open(Dest.UserProfile(u.userId)) }
                })
                Theme.apply(rows)
            }
            val labels = listOf(context.getString(R.string.reactions_all_tab, users.size)) + kinds.map { k -> "$k ${users.count { it.emoji == k }}" }
            body.add(ChipRow(context, labels, 0) { i -> show(if (i == 0) users else users.filter { it.emoji == kinds[i - 1] }) }, MATCH, WRAP) { margins(16.dp, 0, 16.dp, 8.dp) }
            body.addView(rows)
            show(users)
            Theme.apply(body)
        }
    }
}

private fun LinearLayout.message(s: CharSequence) {
    removeAllViews()
    text(s, Type.Body, MATCH) { gravity = Gravity.CENTER; pad(24.dp, 24.dp); color { it.muted } }
    Theme.apply(this)
}

/** Кто прочитал сообщение: «Прочитали» со временем и «Ещё не прочитали». */
@SuppressLint("ViewConstructor")
class ReceiptsSheet(private val screen: AppScreen, private val msg: MessageResponse) : Sheet(screen.context, screen.string(R.string.read_receipts_title)) {
    override fun buildBody(column: LinearLayout) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.add(context.progress(), 40.dp, 40.dp) { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(0, 16.dp, 0, 16.dp) }
        column.addView(body)
        screen.launch {
            val r = try { screen.vm.api.readReceipts(msg.chatId, msg.id) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                body.message(apiErrorText(context, e)); return@launch
            }
            body.removeAllViews()
            section(body, R.string.read_by_section, r.readBy)
            section(body, R.string.read_not_section, r.unreadBy)
            Theme.apply(body)
        }
    }

    private fun section(body: LinearLayout, title: Int, list: List<ReaderInfoResponse>) {
        if (list.isEmpty()) return
        body.text("${context.getString(title)} · ${list.size}", Type.Section, MATCH) { pad(20.dp, 10.dp); color { it.link } }
        for (u in list) body.addView(PersonRow(context, 40, 56).apply {
            val name = u.displayName?.ifBlank { null } ?: u.username ?: "?"
            this.name.text = name
            setSub(u.lastReadAt?.let { formatFullDateTime(it, localeOf(context)) })
            avatar.set(name, u.userId, u.avatarUrl?.let { screen.vm.api.absoluteUrl(it) }, screen.scope)
            setOnClickListener { dismiss(); screen.open(Dest.UserProfile(u.userId)) }
        })
    }
}

/** Правка сообщения: то же поле со стилями, что и при вводе (#243). */
fun showEditDialog(screen: AppScreen, msg: MessageResponse, onSave: (String) -> Unit) {
    val context = screen.context
    lateinit var field: RichEditText
    screen.app.overlays.show(Dialog(context, screen.string(R.string.common_edit), body = {
        field = add(RichEditText(context), MATCH, WRAP) {
            hint = context.getString(R.string.chat_edit_hint)
            themed { p -> applyStyle(composerStyle(context, p)); background = roundRect(p.field, 16f.dp) }
            setMarkdown(msg.body.orEmpty())
        }
        field.askLinks(screen.app.overlays)
        field.post { showKeyboard(field) }
    }, buttons = listOf(
        screen.string(R.string.common_cancel) to { true },
        screen.string(R.string.common_save) to {
            val md = field.markdown().trim()
            if (md.isNotEmpty() && md != msg.body) onSave(md)
            md.isNotEmpty()
        },
    )))
}

/** Уведомления чата (#85): выключить на время или насовсем, текст, звук, вибрация; применяется сразу. */
class ChatNotificationsSheet(
    private val screen: AppScreen, private val chat: ChatResponse,
    private val apply: (muted: Boolean?, until: String?, preview: Boolean?, sound: Boolean?, vibrate: Boolean?) -> Unit,
) : Sheet(screen.context, screen.string(R.string.chat_notifications)) {
    override fun buildBody(column: LinearLayout) {
        fun row(label: Int, icon: Int, action: () -> Unit) = column.addView(menuRow(context, MenuItem(context.getString(label), icon) {}, 52.dp, 22.dp, Type.Body) { dismiss(); action() })
        fun mute(minutes: Long?) = apply(true, minutes?.let { java.time.Instant.now().plusSeconds(it * 60).toString() }, null, null, null)
        if (chat.isMuted()) row(R.string.chat_mute_off, R.drawable.ic_bell) { apply(false, null, null, null, null) }
        else {
            row(R.string.chat_mute_1h, R.drawable.ic_clock) { mute(60) }
            row(R.string.chat_mute_8h, R.drawable.ic_clock) { mute(480) }
            row(R.string.chat_mute_1d, R.drawable.ic_clock) { mute(1440) }
            row(R.string.chat_mute_forever, R.drawable.ic_bell_off) { mute(null) }
        }
        column.vbox(MATCH, WRAP) {
            pad(6.dp, 0)
            switchRow(context.getString(R.string.chat_notify_preview), null, chat.notifyPreview) { apply(null, null, it, null, null) }
            switchRow(context.getString(R.string.chat_notify_sound), null, chat.notifySound) { apply(null, null, null, it, null) }
            switchRow(context.getString(R.string.chat_notify_vibrate), null, chat.notifyVibrate) { apply(null, null, null, null, it) }
        }
    }
}
