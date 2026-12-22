package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.switchRow

/*
 * Диалоги экрана чата на View (#253; раньше — Compose через мост): правка сообщения со стилями,
 * «Просмотры» (кто прочитал), кто поставил реакцию (#59), уведомления чата (#85).
 */

/** Правка сообщения: то же поле со стилями, что и ввод (#243). */
fun showEditMessage(context: Context, overlays: OverlayHost, msg: MessageResponse, onSave: (String) -> Unit) {
    val input = RichInput(context)
    input.setMarkdown(msg.body.orEmpty())
    input.view.hint = context.getString(R.string.chat_edit_hint)
    overlays.show(Dialog(context, context.getString(R.string.common_edit), body = {
        add(LinearLayout(context).apply {
            setPadding(16.dp, 0, 16.dp, 0)
            background = roundRect(Theme.palette.surf, 20f.dp)
            addView(input.view, LinearLayout.LayoutParams(MATCH, WRAP))
        }, MATCH, WRAP)
        input.view.post { showKeyboard(input.view) }
    }, buttons = listOf(
        context.getString(R.string.common_cancel) to { true },
        context.getString(R.string.common_save) to {
            val b = input.markdown().trim()
            if (b.isNotEmpty() && b != msg.body) onSave(b)
            true
        },
    )))
}

/**
 * Строка человека. [version] — `updatedAt` профиля: без него дисковый кэш отдаёт аватарку,
 * загруженную в первый раз (#247).
 */
private fun LinearLayout.personRow(vm: MainViewModel, scope: CoroutineScope, id: String, name: String, avatarUrl: String?, sub: String?, trailing: String? = null, version: String? = null, onClick: (() -> Unit)? = null) = hbox {
    minimumHeight = 52.dp
    val av = AvatarView(context, 36.dp)
    add(av, 36.dp, 36.dp)
    av.set(name, id, Images.versioned(avatarUrl?.let { vm.api.absoluteUrl(it) }, version), scope)
    vbox(0, WRAP) {
        weight = 1f; margins(start = 12.dp)
        text(name, Type.Tab) { singleLine() }
        if (!sub.isNullOrBlank()) text(sub, Type.Subtitle) { color { it.muted }; singleLine() }
    }
    if (trailing != null) text(trailing, Type.Body) { textSize = 20f }
    if (onClick != null) clickable(12f.dp) { onClick() }
}

/** «Просмотры» (бывш. «Кто прочитал»): прочитали и ещё не прочитали. */
fun showReadReceipts(
    context: Context, overlays: OverlayHost, vm: MainViewModel, scope: CoroutineScope, chatId: String, msg: MessageResponse,
    participants: List<ParticipantResponse> = emptyList(), onOpenUser: ((String) -> Unit)? = null,
) {
    lateinit var body: LinearLayout
    lateinit var dialog: Dialog
    // #247: аватарка и её версия — из актуальных участников чата, тап по строке — профиль.
    fun row(col: LinearLayout, userId: String, name: String, avatarUrl: String?, sub: String?) {
        val p = participants.firstOrNull { it.userId == userId }
        col.personRow(vm, scope, userId, p?.displayName ?: name, p?.avatarUrl ?: avatarUrl, sub, version = p?.updatedAt,
            onClick = onOpenUser?.let { open -> { dialog.dismiss(); open(userId) } })
    }
    dialog = Dialog(context, context.getString(R.string.read_receipts_title), body = {
        body = vbox { addView(context.progress(), LinearLayout.LayoutParams(36.dp, 36.dp).apply { gravity = Gravity.CENTER_HORIZONTAL }) }
    }, buttons = listOf(context.getString(R.string.common_close) to { true }))
    overlays.show(dialog)
    scope.launch {
        val r = runCatching { vm.api.readReceipts(chatId, msg.id) }
        body.removeAllViews()
        r.onFailure { body.text(apiErrorText(context, it), Type.Preview) { color { it.danger } } }
        r.onSuccess { res ->
            val locale = localeOf(context)
            val scroll = ScrollView(context)
            val col = context.vbox {}
            scroll.addView(col)
            body.addView(scroll, LinearLayout.LayoutParams(MATCH, minOf(420.dp, (res.readBy.size + res.unreadBy.size + 2) * 56.dp)))
            col.text(context.getString(R.string.read_by_section), Type.Section, MATCH) { color { it.link }; pad(0, 4.dp, 0, 4.dp) }
            if (res.readBy.isEmpty()) col.text("—", Type.Preview) { color { it.muted } }
            for (u in res.readBy) row(col, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt?.let { formatChatListTime(it, locale) })
            col.text(context.getString(R.string.read_not_section), Type.Section, MATCH) { color { it.link }; pad(0, 12.dp, 0, 4.dp) }
            if (res.unreadBy.isEmpty()) col.text("—", Type.Preview) { color { it.muted } }
            for (u in res.unreadBy) row(col, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, null)
        }
        Theme.apply(body)
    }
}

/** Кто поставил реакцию (#59): вкладки «Все» и по эмодзи, тап — профиль. */
fun showReactionUsers(context: Context, overlays: OverlayHost, vm: MainViewModel, scope: CoroutineScope, chatId: String, msg: MessageResponse, initial: String?,
    participants: List<ParticipantResponse> = emptyList(), onOpenUser: (String) -> Unit) {
    lateinit var tabs: LinearLayout
    lateinit var list: LinearLayout
    lateinit var dialog: Dialog
    dialog = Dialog(context, context.getString(R.string.reactions_sheet_title), body = {
        val hs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        hs.addView(tabs)
        addView(hs, LinearLayout.LayoutParams(MATCH, WRAP))
        val sc = ScrollView(context)
        list = context.vbox { addView(context.progress(), LinearLayout.LayoutParams(36.dp, 36.dp).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = 12.dp }) }
        sc.addView(list)
        addView(sc, LinearLayout.LayoutParams(MATCH, 320.dp).apply { topMargin = 8.dp })
    }, buttons = listOf(context.getString(R.string.common_close) to { true }))
    overlays.show(dialog)
    scope.launch {
        val users = runCatching { vm.api.reactionUsers(chatId, msg.id) }.getOrElse {
            list.removeAllViews(); list.text(apiErrorText(context, it), Type.Preview) { color { it.danger } }; Theme.apply(list); return@launch
        }
        var selected: String? = initial
        fun render() {
            tabs.removeAllViews()
            val groups = users.groupBy { it.emoji }
            val entries = listOf<Pair<String?, String>>(null to context.getString(R.string.reactions_all_tab, users.size)) +
                groups.map { (e, l) -> e to "$e ${l.size}" }
            for ((key, label) in entries) tabs.text(label, Type.Tab) {
                pad(14.dp, 8.dp)
                val on = key == selected
                background = roundRect(if (on) Theme.palette.soft else 0, 16f.dp)
                setTextColor(if (on) Theme.palette.link else Theme.palette.muted)
                margins(end = 6.dp)
                clickable(16f.dp) { selected = key; render() }
            }
            list.removeAllViews()
            val shown = if (selected == null) users else users.filter { it.emoji == selected }
            if (shown.isEmpty()) list.text(context.getString(R.string.reactions_empty), Type.Preview) { color { it.muted } }
            for (u in shown) participants.firstOrNull { it.userId == u.userId }.let { p -> list.personRow(vm, scope, u.userId, p?.displayName ?: u.displayName ?: u.username ?: u.userId,
                p?.avatarUrl ?: u.avatarUrl, u.username?.let { "@$it" }, u.emoji, version = p?.updatedAt) {
                dialog.dismiss(); onOpenUser(u.userId)
            } }
            Theme.apply(tabs); Theme.apply(list)
        }
        render()
    }
}

/** Уведомления чата (#85): без звука на час / 8 ч / сутки / навсегда, показ текста, звук, вибрация. */
fun showChatNotifications(
    context: Context, overlays: OverlayHost, chat: ChatResponse,
    apply: (muted: Boolean?, until: String?, preview: Boolean?, sound: Boolean?, vibrate: Boolean?) -> Unit,
) {
    lateinit var dialog: Dialog
    dialog = Dialog(context, context.getString(R.string.chat_notifications), body = {
        fun option(label: Int, onClick: () -> Unit) = text(context.getString(label), Type.Body, MATCH) {
            pad(4.dp, 12.dp, 4.dp, 12.dp)
            clickable(10f.dp) { dialog.dismiss(); onClick() }
        }
        val now = java.time.Instant.now()
        if (chat.isMuted(now)) option(R.string.chat_mute_off) { apply(false, null, null, null, null) }
        for ((min, label) in listOf(60L to R.string.chat_mute_1h, 8 * 60L to R.string.chat_mute_8h, 24 * 60L to R.string.chat_mute_1d)) {
            option(label) { apply(true, now.plusSeconds(min * 60).toString(), null, null, null) }
        }
        option(R.string.chat_mute_forever) { apply(true, null, null, null, null) }
        add(View(context), MATCH, 1) { setBackgroundColor(Theme.palette.line); margins(top = 4.dp, bottom = 4.dp) }
        switchRow(context.getString(R.string.chat_notify_preview), checked = chat.notifyPreview) { apply(null, null, it, null, null) }
        switchRow(context.getString(R.string.chat_notify_sound), checked = chat.notifySound) { apply(null, null, null, it, null) }
        switchRow(context.getString(R.string.chat_notify_vibrate), checked = chat.notifyVibrate) { apply(null, null, null, null, it) }
    }, buttons = listOf(context.getString(R.string.common_close) to { true }))
    overlays.show(dialog)
}
