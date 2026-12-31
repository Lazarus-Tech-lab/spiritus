package ru.spiritus.android.ui.search

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.PendingShare
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chats.ChatListMode
import ru.spiritus.android.ui.chats.ChatRow
import ru.spiritus.android.ui.chats.chatPreview
import ru.spiritus.android.ui.chats.chatTitle
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.widgets.SAVED_AVATAR_COLOR
import ru.spiritus.android.ui.widgets.topBar

/** Строка списка: заголовок секции, чат или человек. */
sealed class PickRow {
    class Header(val title: String) : PickRow()
    class Chat(val chat: ChatResponse) : PickRow()
    class User(val user: UserResponse) : PickRow()
}

/** Общий список чатов/людей со строкой поиска (поиск, пересылка, «Поделиться»). */
abstract class ListPickerScreen : AppScreen() {
    protected lateinit var field: EditText
    private lateinit var listView: RecyclerView
    private lateinit var empty: FrameLayout
    private var rows: List<PickRow> = emptyList()
    protected var chats: List<ChatResponse> = emptyList()
    protected abstract val titleRes: Int
    protected open val autoFocus: Boolean get() = false

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(titleRes), onBack = { close() })
        vbox {
            pad(16.dp, 4.dp, 16.dp, 8.dp)
            field = add(textField(context, string(R.string.common_search)), MATCH, 48.dp)
        }
        val box = FrameLayout(context)
        addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f))
        listView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = Adapter()
            clipToPadding = false
            insetsPadding(bottom = true)
        }
        box.addView(listView, FrameLayout.LayoutParams(MATCH, MATCH))
        empty = FrameLayout(context)
        box.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) = onQuery(e.toString().trim())
        })
        if (autoFocus) field.post { showKeyboard(field) }
    }

    private var loaded = false
    override fun onShown() {
        if (loaded) return
        loaded = true
        launch {
            chats = vm.repo.cachedChats()
            onQuery(field.text.toString().trim())
            runCatching { vm.repo.loadChatHead() }.onSuccess { chats = it.chats; onQuery(field.text.toString().trim()) }
        }
    }

    /** Чаты по названию (без SECRET — в общих списках их нет). */
    protected fun matchChats(q: String): List<ChatResponse> {
        val self = vm.selfUser.value?.id
        val lq = q.removePrefix("@").lowercase()
        return chats.filter { c ->
            c.type != "SECRET" && (lq.isEmpty() || chatTitle(context, c, self).lowercase().contains(lq) ||
                c.otherParticipant(self)?.username?.lowercase()?.contains(lq) == true)
        }
    }

    protected abstract fun onQuery(q: String)
    protected open fun onPickChat(chat: ChatResponse) {}
    protected open fun onPickUser(user: UserResponse) {}

    protected fun show(list: List<PickRow>, emptyText: String?) {
        rows = list
        listView.adapter?.notifyDataSetChanged()
        empty.removeAllViews()
        empty.visible = list.isEmpty() && emptyText != null
        if (empty.visible) empty.addView(context.emptyState(emptyText!!))
        Theme.apply(empty)
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = when (rows[position]) { is PickRow.Header -> 0; else -> 1 }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) context.textView(null, Type.Section).apply { color { it.link }; pad(20.dp, 12.dp, 20.dp, 6.dp) }
            else ChatRow(context)
            v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val self = vm.selfUser.value?.id
            when (val r = rows[position]) {
                is PickRow.Header -> (h.itemView as TextView).text = r.title
                is PickRow.Chat -> (h.itemView as ChatRow).apply {
                    setMode(ChatListMode.PHONE)
                    bindBackground(r.chat.type == "SELF", false)
                    val c = r.chat
                    val other = c.otherParticipant(self)
                    title.text = chatTitle(context, c, self)
                    preview.text = chatPreview(context, c, self)
                    time.text = ""
                    when (c.type) {
                        "SELF" -> avatar.setIcon(R.drawable.ic_bookmark, SAVED_AVATAR_COLOR)
                        "DIRECT" -> avatar.set(other?.displayName ?: title.text.toString(), other?.userId ?: c.id, Images.versioned(other?.avatarUrl?.let { vm.api.absoluteUrl(it) }, other?.updatedAt), scope)
                        else -> avatar.set(title.text.toString(), c.id, Images.versioned(c.avatarUrl?.let { vm.api.absoluteUrl(it) }, c.updatedAt), scope)
                    }
                    for (v in listOf(badge, channelIcon, mutedIcon, pinIcon, ticks)) v.visibility = View.GONE
                    setOnClickListener { onPickChat(c) }
                }
                is PickRow.User -> (h.itemView as ChatRow).apply {
                    setMode(ChatListMode.PHONE)
                    bindBackground(false, false)
                    val u = r.user
                    title.text = u.displayName
                    preview.text = "@${u.username}"
                    time.text = ""
                    avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
                    avatar.setOnline(u.online)
                    for (v in listOf(badge, channelIcon, mutedIcon, pinIcon, ticks)) v.visibility = View.GONE
                    setOnClickListener { onPickUser(u) }
                }
            }
            Theme.apply(h.itemView)
        }
    }
}

/** Глобальный поиск: чаты по названию и люди по имени/нику (кнопка поиска в ленте). */
class GlobalSearchScreen : ListPickerScreen() {
    override val dest: Dest get() = Dest.GlobalSearch
    override val titleRes: Int get() = R.string.global_search_title
    override val autoFocus: Boolean get() = true
    private var job: Job? = null

    override fun onQuery(q: String) {
        job?.cancel()
        if (q.isBlank()) { show(emptyList(), string(R.string.redesign_search_hint)); return }
        val chatRows = matchChats(q).map { PickRow.Chat(it) }
        show(section(R.string.chats_title, chatRows), null)
        job = launch {
            delay(300)
            val users = runCatching { vm.api.searchUsers(q.removePrefix("@")) }.getOrDefault(emptyList()).filter { it.id != vm.selfUser.value?.id }
            val all = section(R.string.chats_title, chatRows) + section(R.string.redesign_people, users.map { PickRow.User(it) })
            show(all, string(R.string.chat_no_results))
        }
    }

    private fun section(title: Int, rows: List<PickRow>) = if (rows.isEmpty()) emptyList() else listOf(PickRow.Header(string(title))) + rows

    override fun onPickChat(chat: ChatResponse) = open(Dest.Chat(chat.id))
    override fun onPickUser(user: UserResponse) = open(Dest.UserProfile(user.id))
}

/** Переслать сообщения (#10): выбор чата, пересылка каждого, переход в чат назначения. */
class ForwardPickerScreen(private val sourceChatId: String, private val ids: List<String>) : ListPickerScreen() {
    override val dest: Dest get() = Dest.ForwardPicker(sourceChatId, ids)
    override val titleRes: Int get() = R.string.chat_forward_to
    private var busy = false

    override fun onQuery(q: String) = show(matchChats(q).map { PickRow.Chat(it) }, string(R.string.chat_no_results))

    override fun onPickChat(chat: ChatResponse) {
        if (busy) return
        busy = true
        launch {
            var error: Throwable? = null
            for (id in ids) runCatching { vm.api.forwardMessage(chat.id, id) }.onFailure { if (error == null) error = it }
            busy = false
            if (error != null) app.toast(apiErrorText(context, error)) else { app.toast(string(R.string.chat_forwarded)); app.replaceRoot(Dest.Chat(chat.id)) }
        }
    }
}

/** #709: switch_inline_query — выбор чата, в нём черновик «@bot запрос» (Drafts) и переход в чат. */
class InlinePickerScreen(private val botUsername: String, private val query: String) : ListPickerScreen() {
    override val dest: Dest get() = Dest.InlinePicker(botUsername, query)
    override val titleRes: Int get() = R.string.inline_pick_chat

    override fun onQuery(q: String) = show(matchChats(q).map { PickRow.Chat(it) }, string(R.string.chat_no_results))

    override fun onPickChat(chat: ChatResponse) {
        ru.spiritus.android.core.Drafts.set(context, vm.api.server?.id, chat.id, ru.spiritus.android.core.inlineText(botUsername, query))
        app.replaceRoot(Dest.Chat(chat.id))
    }
}

/** #586: поделиться профилем — выбор чата, отправка карточки-контакта, переход в чат. */
class ContactSharePickerScreen(private val userId: String) : ListPickerScreen() {
    override val dest: Dest get() = Dest.ContactShare(userId)
    override val titleRes: Int get() = R.string.contact_share_title
    private var busy = false

    override fun onQuery(q: String) = show(matchChats(q).map { PickRow.Chat(it) }, string(R.string.chat_no_results))

    override fun onPickChat(chat: ChatResponse) {
        if (busy) return
        busy = true
        launch {
            runCatching { vm.api.sendMessage(chat.id, null, null, null, contactUserId = userId) }
                .onSuccess { app.toast(string(R.string.contact_share_sent)); app.replaceRoot(Dest.Chat(chat.id)) }
                .onFailure { app.toast(apiErrorText(context, it)) }
            busy = false
        }
    }
}

/** «Поделиться» в Spiritus из другого приложения: выбор чата → чат с окном отправки. */
class SharePickerScreen : ListPickerScreen() {
    override val dest: Dest? get() = null
    override val titleRes: Int get() = R.string.redesign_share_to

    override fun onQuery(q: String) = show(matchChats(q).map { PickRow.Chat(it) }, string(R.string.chat_no_results))

    override fun onPickChat(chat: ChatResponse) {
        val share = PendingShare.pending ?: run { close(); return }
        PendingShare.target = chat.id to share
        PendingShare.pending = null
        app.replaceRoot(Dest.Chat(chat.id))
    }

    override fun onDestroy() { if (PendingShare.target == null) PendingShare.pending = null }

}

