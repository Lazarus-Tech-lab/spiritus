package ru.spiritus.android.ui.chat

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.data.TopicResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.canManageTopic
import ru.spiritus.android.ui.kit.tint
import ru.spiritus.android.ui.isTopicMuted
import ru.spiritus.android.ui.chats.chatPreview
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.topBar

/** #424: список тем форума-группы — General первой, у каждой темы последнее сообщение и непрочитанные. */
class TopicsScreen(private val chatId: String) : AppScreen() {
    override val dest: Dest get() = Dest.Topics(chatId)
    private lateinit var list: LinearLayout
    private lateinit var titleBar: LinearLayout
    private var topics: List<TopicResponse> = emptyList()
    private var chat: ChatResponse? = null
    private var loaded = false

    private val selfId: String? get() = vm.selfUser.value?.id

    override fun build(): View {
        val root = context.vbox {
            bg { it.surf }
            topBar(string(R.string.topics_title), onBack = { close() })
            val scroll = ScrollView(context)
            addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
            scroll.addView(context.vbox {
                pad(12.dp, 12.dp, 12.dp, 24.dp)
                insetsPadding(bottom = true)
                button(string(R.string.topics_new)) { createTopic() }
                list = vbox(MATCH, WRAP) { margins(top = 12.dp) }
            })
        }
        launch {
            SseHub.events.collect { event ->
                val p = (event as? SseHub.SseEvent.Chat)?.payload
                if (p != null && p.chatId == chatId && p.type in LIVE_TYPES) reload()
                else if (event is SseHub.SseEvent.Notification && event.payload.chatId == chatId) reload()
                else if (event is SseHub.SseEvent.Connected) reload()
            }
        }
        return root
    }

    override fun onShown() { reload() }

    private fun reload() {
        launch {
            runCatching {
                chat = vm.repo.refreshChat(chatId)
                topics = vm.api.topics(chatId)
            }.onSuccess { loaded = true; render() }
                .onFailure { if (!loaded) app.toast(apiErrorText(context, it)) }
        }
    }

    private fun render() {
        list.removeAllViews()
        val c = chat
        if (topics.isEmpty()) {
            list.text(string(R.string.topics_empty), Type.Body, MATCH) { gravity = Gravity.CENTER; color { it.muted }; pad(0, 24.dp, 0, 0) }
        }
        for (t in topics) list.hbox(MATCH, WRAP) {
            gravity = Gravity.CENTER_VERTICAL
            pad(16.dp, 10.dp, 16.dp, 10.dp)
            margins(bottom = 8.dp)
            themed { p -> background = roundRect(p.bg, 16f.dp) }
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            val label = buildString {
                if (!t.iconEmoji.isNullOrBlank()) append(t.iconEmoji).append(' ')
                append(t.title)
                if (t.closed) append("  🔒")
            }
            val muted = isTopicMuted(t.mutedUntil)
            col.text(label, Type.Body) { singleLine() }
            val preview = if (c != null && t.lastMessage != null) chatPreview(context, c.copy(lastMessage = t.lastMessage), selfId) else ""
            col.text(preview, Type.Subtitle) { singleLine(); color { it.muted }; margins(top = 2.dp) }
            val time = formatChatListTime(t.lastMessage?.createdAt, localeOf(context))
            text(time, Type.Subtitle) { color { it.muted }; margins(start = 8.dp) }
            if (muted) {
                val bell = android.widget.ImageView(context).apply { setImageResource(R.drawable.ic_bell_off); tint { it.muted } }
                addView(bell, LinearLayout.LayoutParams(16.dp, 16.dp).apply { marginStart = 6.dp })
            }
            if (t.unreadCount > 0) {
                text(if (t.unreadCount > 999) "999+" else t.unreadCount.toString(), Type.Subtitle) {
                    pad(8.dp, 2.dp, 8.dp, 2.dp)
                    margins(start = 8.dp)
                    themed { p -> background = roundRect(if (muted) p.muted else p.accent, 11f.dp); setTextColor(p.onAccent) }
                }
            }
            clickable(16f.dp) { open(Dest.Chat(chatId, null, t.id, t.general)) }
            setOnLongClickListener { topicMenu(t); true }
        }
        Theme.apply(list)
    }

    private fun topicMenu(t: TopicResponse) {
        val muted = isTopicMuted(t.mutedUntil)
        val muteItem = MenuItem(string(if (muted) R.string.topics_unmute else R.string.topics_mute), if (muted) R.drawable.ic_bell else R.drawable.ic_bell_off) { setMuted(t, !muted) }
        if (!canManageTopic(chat?.role, t.createdBy, selfId, t.general)) {
            app.overlays.show(Sheet(context, null, listOf(muteItem)))
            return
        }
        val items = mutableListOf(
            muteItem,
            MenuItem(string(R.string.topics_rename), R.drawable.ic_edit) { renameTopic(t) },
            MenuItem(string(if (t.closed) R.string.topics_open else R.string.topics_close), if (t.closed) R.drawable.ic_lock_open else R.drawable.ic_lock) { setClosed(t, !t.closed) },
            MenuItem(string(R.string.topics_delete), R.drawable.ic_trash, danger = true) {
                app.overlays.confirm(context, string(R.string.topics_delete), string(R.string.topics_delete_confirm),
                    string(R.string.topics_delete), danger = true) {
                    call { vm.api.deleteTopic(chatId, t.id) }
                }
            },
        )
        app.overlays.show(Sheet(context, null, items))
    }

    private fun createTopic() {
        app.overlays.prompt(context, string(R.string.topics_new), hint = string(R.string.topics_name_hint), confirm = string(R.string.topics_create)) { name ->
            val v = name.trim()
            if (v.isEmpty() || v.length > 128) return@prompt false
            launch {
                runCatching { vm.api.createTopic(chatId, v) }
                    .onSuccess { reload(); open(Dest.Chat(chatId, null, it.id, it.general)) }
                    .onFailure { app.toast(apiErrorText(context, it)) }
            }
            true
        }
    }

    private fun renameTopic(t: TopicResponse) {
        app.overlays.prompt(context, string(R.string.topics_rename), initial = t.title, confirm = string(R.string.topics_rename)) { name ->
            val v = name.trim()
            if (v.isEmpty() || v.length > 128) return@prompt false
            call { vm.api.updateTopic(chatId, t.id, title = v) }
            true
        }
    }

    private fun setMuted(t: TopicResponse, muted: Boolean) = call { vm.api.setTopicMuted(chatId, t.id, muted) }

    private fun setClosed(t: TopicResponse, closed: Boolean) = call { vm.api.updateTopic(chatId, t.id, closed = closed) }

    private fun call(block: suspend () -> Unit) {
        launch {
            runCatching { block() }
                .onSuccess { reload() }
                .onFailure { app.toast(apiErrorText(context, it)) }
        }
    }

    private companion object {
        val LIVE_TYPES = setOf(
            ChatEventPayload.CHAT_TOPICS, ChatEventPayload.MESSAGE_CREATED, ChatEventPayload.CHAT_READ, ChatEventPayload.CHAT_UPDATED
        )
    }
}
