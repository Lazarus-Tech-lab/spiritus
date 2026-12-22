package ru.spiritus.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CreateChatRequest
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.AttachmentsView
import ru.spiritus.android.ui.chat.MediaViewer
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.formatDateOnly
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.layoutGravity
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.ChipRow
import ru.spiritus.android.ui.widgets.PersonRow
import ru.spiritus.android.ui.widgets.RowsAdapter
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.changeAvatar
import ru.spiritus.android.ui.widgets.errorLine
import ru.spiritus.android.ui.widgets.labeledField
import ru.spiritus.android.ui.widgets.list
import ru.spiritus.android.ui.widgets.page
import ru.spiritus.android.ui.widgets.sectionGap
import ru.spiritus.android.ui.widgets.sectionTitle
import ru.spiritus.android.ui.widgets.setOrHide
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsPage
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow
import ru.spiritus.android.ui.widgets.titleFor

/** «в сети» / «Был в сети 12:30» / «не в сети». */
fun presenceLabel(context: Context, online: Boolean, lastSeenAt: String?): String {
    if (online) return context.getString(R.string.presence_online)
    val seen = lastSeenAt?.let { formatChatListTime(it, localeOf(context)) }.orEmpty()
    return if (seen.isBlank()) context.getString(R.string.presence_offline) else context.getString(R.string.presence_last_seen, seen)
}

fun roleLabelRes(role: String?): Int = when (role) {
    "OWNER" -> R.string.role_owner
    "ADMIN" -> R.string.role_admin
    "POSTER" -> R.string.role_poster
    "SUBSCRIBER" -> R.string.role_subscriber
    else -> R.string.role_member
}

private fun userSub(context: Context, u: UserResponse) =
    "@${u.username} · " + (u.statusText?.takeIf { it.isNotBlank() } ?: presenceLabel(context, u.online, u.lastSeenAt))

/** Поиск людей по никнейму с задержкой 350 мс; пустой запрос — [onIdle]. */
private class UserSearch(private val owner: AppScreen, private val onIdle: () -> Unit, private val onLoading: () -> Unit, private val onResult: (List<UserResponse>, String?) -> Unit) {
    private var job: Job? = null
    fun search(raw: String) {
        job?.cancel()
        val q = raw.trim().removePrefix("@")
        if (q.isBlank()) { onIdle(); return }
        job = owner.launch {
            delay(350)
            onLoading()
            try { onResult(owner.vm.api.searchUsers(q), null) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { onResult(emptyList(), apiErrorText(owner.context, e)) }
        }
    }
}

/** «Новый чат» (макет §2.6/§2.14): поиск, «Новая группа», «Новый канал», люди. */
class NewChatScreen : AppScreen() {
    override val dest: Dest get() = Dest.NewChat
    private lateinit var state: StateFrame
    private var recent: List<UserResponse> = emptyList()
    private val adapter = RowsAdapter<UserResponse, PersonRow>({ it.id }, { parent, item ->
        PersonRow(parent.context).apply { setOnClickListener { hideKeyboard(this); item()?.let { startChat(it) } } }
    }) { row, u -> row.bind(u, vm, scope, userSub(context, u)) }

    override fun build(): View = page(string(R.string.new_chat_title), ime = true) {
        val search = UserSearch(this@NewChatScreen, { showRecent() }, { if (adapter.items.isEmpty()) state.loading() }) { users, err ->
            adapter.items = users
            when {
                err != null -> state.error(err)
                users.isEmpty() -> state.empty(string(R.string.search_users_no_results))
                else -> state.content()
            }
        }
        searchField(string(R.string.redesign_search_people)) { search.search(it) }
        action(R.drawable.ic_group, R.string.drawer_new_group) { open(Dest.CreateGroup) }
        action(R.drawable.ic_channel, R.string.drawer_new_channel) { open(Dest.CreateChannel) }
        sectionGap().margins(top = 8.dp)
        sectionTitle(string(R.string.redesign_people))
        state = add(StateFrame(context, context.list(adapter).apply { insetsPadding(bottom = true) }), MATCH, 0) { weight = 1f }
        launch {
            // Люди, с которыми уже есть переписка, — чтобы не искать каждого по никнейму.
            val selfId = vm.selfUser.value?.id
            recent = runCatching { vm.api.chats(null, 100).items }.getOrDefault(emptyList())
                .flatMap { it.participants }.filter { it.userId != selfId }.distinctBy { it.userId }
                .map { UserResponse(it.userId, it.username, it.displayName, it.avatarUrl, it.statusText, it.online, it.lastSeenAt, it.updatedAt) }
                .sortedBy { it.displayName.lowercase() }
            showRecent()
        }
    }

    private fun showRecent() {
        adapter.items = recent
        if (recent.isEmpty()) state.empty(string(R.string.search_users_empty)) else state.content()
    }

    private fun LinearLayout.action(iconRes: Int, label: Int, onClick: () -> Unit) = hbox(MATCH, 60.dp) {
        pad(20.dp, 0)
        frame(40.dp, 40.dp) {
            themed { p -> background = oval(p.soft) }
            icon(iconRes, 22.dp, { it.link }) { layoutGravity = Gravity.CENTER }
        }
        text(string(label), Type.RowTitle) { margins(start = 18.dp) }
        clickable { onClick() }
    }

    private fun startChat(u: UserResponse) = launch {
        try {
            val chat = vm.api.createChat(CreateChatRequest(type = "DIRECT", participantIds = listOf(u.id)))
            app.replaceRoot(Dest.Chat(chat.id))
        } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
    }
}

/** Создание группы или канала: название, выбор людей, для канала — роли. */
class CreateChatScreen(private val channel: Boolean) : AppScreen() {
    override val dest: Dest get() = if (channel) Dest.CreateChannel else Dest.CreateGroup
    private val selected = LinkedHashMap<String, Pair<UserResponse, String>>()
    private lateinit var title: EditText
    private lateinit var chosen: LinearLayout
    private lateinit var results: LinearLayout
    private lateinit var error: TextView
    private lateinit var create: TextView
    private var found: List<UserResponse> = emptyList()
    private var busy = false

    override fun build(): View = page(string(if (channel) R.string.drawer_new_channel else R.string.drawer_new_group), ime = true) {
        add(ScrollView(context), MATCH, 0) {
            weight = 1f
            addView(context.vbox {
                pad(0, 8.dp, 0, 16.dp)
                vbox {
                    pad(16.dp, 0)
                    title = labeledField(string(if (channel) R.string.new_channel_title_hint else R.string.new_group_title_hint), maxLength = 255,
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { render() }
                }
                sectionTitle(string(R.string.chat_participants))
                chosen = vbox()
                val search = UserSearch(this@CreateChatScreen, { found = emptyList(); renderResults() }, {}) { users, err ->
                    found = users
                    error.setOrHide(err)
                    renderResults()
                }
                searchField(string(R.string.redesign_search_people)) { search.search(it) }
                results = vbox()
            })
        }
        vbox {
            pad(16.dp, 8.dp, 16.dp, 12.dp)
            error = errorLine()
            create = button(string(R.string.create_chat_btn)) { submit() }
            create.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 8.dp }
            insetsPadding(bottom = true)
        }
        render()
    }

    private fun render() {
        if (!::create.isInitialized) return
        val ok = !busy && title.text.isNotBlank() && (channel || selected.isNotEmpty())
        create.isEnabled = ok
        create.alpha = if (ok) 1f else 0.5f
        create.setText(if (busy) R.string.common_loading else R.string.create_chat_btn)
    }

    private fun toggle(u: UserResponse) {
        if (selected.remove(u.id) == null) selected[u.id] = u to "SUBSCRIBER"
        renderChosen(); renderResults(); render()
    }

    private fun renderChosen() {
        chosen.removeAllViews()
        for ((u, role) in selected.values.toList()) {
            chosen.add(PersonRow(context, 40, 56)) {
                bind(u, vm, scope)
                trailing.addView(ImageView(context).apply { setImageResource(R.drawable.ic_close); themed { p -> imageTintList = android.content.res.ColorStateList.valueOf(p.muted) } }, 24.dp, 24.dp)
                contentDescription = string(R.string.common_remove) + " " + u.displayName
                setOnClickListener { toggle(u) }
            }
            if (channel) chosen.add(ChipRow(context, ROLES.map { string(roleLabelRes(it)) }, ROLES.indexOf(role)) { selected[u.id] = u to ROLES[it] }) {
                margins(74.dp, 0, 8.dp, 0)
            }
        }
    }

    private fun renderResults() {
        results.removeAllViews()
        for (u in found) results.add(PersonRow(context)) {
            bind(u, vm, scope, userSub(context, u))
            if (u.id in selected) trailing.addView(ImageView(context).apply { setImageResource(R.drawable.ic_check); themed { p -> imageTintList = android.content.res.ColorStateList.valueOf(p.accent) } }, 24.dp, 24.dp)
            setOnClickListener { toggle(u) }
        }
    }

    private fun submit() {
        if (busy) return
        busy = true
        render()
        launch {
            try {
                fun ids(role: String) = selected.values.filter { it.second == role }.map { it.first.id }
                val req = if (channel) CreateChatRequest("CHANNEL", title.text.toString().trim(), allowComments = true,
                    participantIds = ids("ADMIN"), posterIds = ids("POSTER"), subscriberIds = ids("SUBSCRIBER"))
                else CreateChatRequest("GROUP", title.text.toString().trim(), participantIds = selected.keys.toList())
                app.replaceRoot(Dest.Chat(vm.api.createChat(req).id))
            } catch (e: Exception) {
                error.setOrHide(apiErrorText(context, e))
            } finally {
                busy = false
                render()
            }
        }
    }

    private companion object { val ROLES = listOf("SUBSCRIBER", "POSTER", "ADMIN") }
}

/** Профиль собеседника: фото, «в сети», чат/секретный чат/поиск, никнейм и статус, вложения личного чата. */
class UserProfileScreen(override val dest: Dest.UserProfile) : AppScreen() {
    private val userId get() = dest.userId
    private var user: UserResponse? = null
    private var directId: String? = null
    private var busy = false
    private lateinit var state: StateFrame
    private val avatar by lazy { AvatarView(context, 112.dp) }
    private lateinit var name: TextView
    private lateinit var presence: TextView
    private lateinit var info: LinearLayout
    private lateinit var buttons: LinearLayout

    override fun build(): View {
        val attachments = AttachmentsView(this, { directId })
        // Шапка прокручивается вместе с вложениями: список один, иначе сетка внутри прокрутки не переиспользует ячейки.
        val header = context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            pad(16.dp, 12.dp, 16.dp, 12.dp)
            add(avatar, 112.dp, 112.dp)
            name = text("", Type.Screen) { margins(top = 12.dp); gravity = Gravity.CENTER }
            presence = text("", Type.Preview) { color { it.muted }; margins(top = 6.dp) }
            buttons = hbox(WRAP, WRAP) { margins(top = 18.dp) }
            info = settingsGroup(null) {}
            info.margins(top = 18.dp)
        }
        attachments.setHeader(header)
        avatar.setOnClickListener { user?.avatarUrl?.let { url -> MediaViewer.showAvatar(this, Images.versioned(vm.api.absoluteUrl(url), user?.updatedAt)!!) } }
        launch {
            // #31: профиль из кэша — мгновенно, сеть догоняет и переписывает.
            vm.repo.cachedUser(userId)?.let { if (user == null) show(it) }
            try {
                show(vm.repo.refreshUser(userId))
            } catch (e: Exception) {
                if (user == null) state.error(apiErrorText(context, e)) { close() }
            }
        }
        launch {
            // Существующий личный чат ищем без создания (#57).
            directId = runCatching {
                vm.api.chats(null, 100).items.firstOrNull { c -> c.type == "DIRECT" && c.participants.any { it.userId == userId } }?.id
            }.getOrNull()
            attachments.reload()
        }
        return page("", surf = true, actions = {
            iconButton(R.drawable.ic_share, string(R.string.redesign_share_profile), { it.text }) {
                user?.let { u ->
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "@" + u.username), null))
                }
            }
        }) { state = add(StateFrame(context, attachments.view), MATCH, 0) { weight = 1f } }
    }

    private fun show(u: UserResponse) {
        user = u
        state.content()
        avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
        name.text = u.displayName
        presence.text = presenceLabel(context, u.online, u.lastSeenAt)
        buttons.removeAllViews()
        if (u.id != vm.selfUser.value?.id) {
            fun action(iconRes: Int, label: Int, onClick: () -> Unit) = buttons.vbox(92.dp, WRAP) {
                gravity = Gravity.CENTER
                themed { p -> background = roundRect(p.bg, 16f.dp) }
                pad(4.dp, 10.dp)
                margins(start = 4.dp, end = 4.dp)
                icon(iconRes, 24.dp, { it.link })
                text(string(label), Type.Caption) { color { it.link }; gravity = Gravity.CENTER; margins(top = 6.dp) }
                clickable(16f.dp, { it.bg }) { onClick() }
            }
            action(R.drawable.ic_chats, R.string.profile_chat_short) { withDirect { app.replaceRoot(Dest.Chat(it)) } }
            action(R.drawable.ic_lock, R.string.redesign_secret_short) { startSecret(u) }
            action(R.drawable.ic_search, R.string.common_search) { withDirect { open(Dest.SearchInChat(it)) } }
        }
        info.removeAllViews()
        info.settingsRow("@" + u.username, "", string(R.string.profile_username_caption)) {
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("username", "@" + u.username))
            app.toast(string(R.string.chat_copied))
        }
        u.statusText?.takeIf { it.isNotBlank() }?.let { info.settingsRow(it, "", string(R.string.profile_status_text), onClick = null) }
    }

    private fun withDirect(onReady: (String) -> Unit) = guarded {
        val id = directId ?: vm.api.createChat(CreateChatRequest(type = "DIRECT", participantIds = listOf(userId))).id.also { directId = it }
        onReady(id)
    }

    private fun startSecret(u: UserResponse) = guarded {
        app.replaceRoot(Dest.Chat(vm.api.createChat(CreateChatRequest(type = "SECRET", participantIds = listOf(u.id))).id))
    }

    private fun guarded(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        launch { try { block() } catch (e: Exception) { app.toast(apiErrorText(context, e)) } finally { busy = false } }
    }
}

/** «О чате»: аватарка и описание (#82), настройки канала, участники и роли, вложения. */
class ChatInfoScreen(override val dest: Dest.ChatInfo) : AppScreen() {
    private val chatId get() = dest.chatId
    private var chat: ChatResponse? = null
    private lateinit var state: StateFrame
    private lateinit var column: LinearLayout

    override fun build(): View {
        launch { reload() }
        launch {
            // #82: описание/аватарку меняют с других устройств — перечитываем чат по chat.updated.
            SseHub.events.collect { e ->
                if (e is SseHub.SseEvent.Chat && e.payload.chatId == chatId && e.payload.type == ChatEventPayload.CHAT_UPDATED) reload()
            }
        }
        val scroll = ScrollView(context).apply {
            clipToPadding = false
            insetsPadding(bottom = true)
            column = context.vbox { pad(12.dp, 8.dp, 12.dp, 24.dp) }
            addView(column, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        return page(string(R.string.chat_info), surf = true, actions = {
            iconButton(R.drawable.ic_search, string(R.string.redesign_search_in_chat), { it.text }) { open(Dest.SearchInChat(chatId)) }
        }) { state = add(StateFrame(context, scroll), MATCH, 0) { weight = 1f } }
    }

    private suspend fun reload() {
        try { show(vm.api.chat(chatId)) } catch (e: Exception) {
            if (chat == null) state.error(apiErrorText(context, e)) { state.loading(); launch { reload() } }
        }
    }

    private fun act(block: suspend () -> Unit) = launch { try { block() } catch (e: Exception) { app.toast(apiErrorText(context, e)) } }

    private fun show(c: ChatResponse) {
        chat = c
        state.content()
        val selfId = vm.selfUser.value?.id
        val role = c.participants.firstOrNull { it.userId == selfId }?.role
        val shared = c.type == "GROUP" || c.type == "CHANNEL"
        val owner = role == "OWNER" && shared
        // #82: описание и аватарку правят OWNER и ADMIN (как на бэкенде).
        val editor = (role == "OWNER" || role == "ADMIN") && shared
        column.removeAllViews()
        column.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            pad(0, 4.dp, 0, 8.dp)
            val row = PersonRow(context, 96)
            val av = row.avatar
            (av.parent as android.view.ViewGroup).removeView(av)
            add(av, 96.dp, 96.dp)
            row.bind(c, vm, scope)
            if (editor) {
                av.contentDescription = string(R.string.chat_profile_change_avatar)
                av.setOnClickListener { editAvatar(c) }
                text(string(R.string.chat_profile_change_avatar), Type.Tab) { color { it.link }; pad(12.dp, 10.dp); clickable(16f.dp) { editAvatar(c) } }
            }
            text(c.titleFor(context, selfId), Type.Screen) { gravity = Gravity.CENTER; margins(top = if (editor) 0 else 10.dp) }
            text(when (c.type) {
                "GROUP" -> string(R.string.chat_group_members, c.participants.size)
                "CHANNEL" -> string(R.string.chat_channel_subscribers)
                "SELF" -> ""
                "SECRET" -> string(R.string.secret_hint_expires)
                else -> c.otherParticipant(selfId)?.let { presenceLabel(context, it.online, it.lastSeenAt) }.orEmpty()
            }, Type.Preview) { color { it.muted }; gravity = Gravity.CENTER; margins(top = 4.dp) }
        }
        if (shared) column.settingsGroup(string(R.string.chat_profile_description)) {
            text(c.description?.takeIf { it.isNotBlank() } ?: string(R.string.chat_profile_no_description), Type.Body, MATCH) {
                color { if (c.description.isNullOrBlank()) it.muted else it.text }
                pad(18.dp, 6.dp, 18.dp, 10.dp)
            }
            if (editor) settingsRow(string(R.string.chat_profile_edit)) {
                app.overlays.prompt(context, string(R.string.chat_profile_description), c.description.orEmpty(), string(R.string.chat_profile_description_hint), string(R.string.common_save)) { t ->
                    act { show(vm.api.updateChatProfile(chatId, t.trim().take(255))) }
                    true
                }
            }
        }.margins(top = 12.dp)
        if (c.type == "CHANNEL") column.settingsGroup(null) {
            val sw = switchRow(string(R.string.chat_allow_comments), string(R.string.chat_allow_comments_desc), c.allowComments) { v ->
                if (v != chat?.allowComments) launch {
                    try { show(vm.api.updateChannelSettings(chatId, v)) } catch (e: Exception) { app.toast(apiErrorText(context, e)); chat?.let { show(it) } }
                }
            }
            if (role != "OWNER") { sw.isEnabled = false; (sw.parent as View).isClickable = false }
        }.margins(top = 12.dp)
        column.settingsGroup(null) {
            settingsRow(string(R.string.redesign_attachments)) { open(Dest.Attachments(chatId)) }
        }.margins(top = 12.dp)
        column.settingsGroup(string(R.string.chat_participants) + " · " + c.participants.size) {
            if (owner) settingsRow(string(R.string.chat_add_participant), iconRes = R.drawable.ic_person_add) { addParticipant(c) }
            for (p in c.participants) add(PersonRow(context, 44, 62)) {
                bind(p, vm, scope, "@${p.username}" + (p.role?.let { " · " + string(roleLabelRes(it)) } ?: ""))
                setOnClickListener { if (p.userId != selfId) open(Dest.UserProfile(p.userId)) }
                if (owner && p.userId != selfId) {
                    trailing.iconButton(R.drawable.ic_edit, string(R.string.chat_change_role)) { manage(c, p) }
                    setOnLongClickListener { manage(c, p); true }
                }
            }
        }.margins(top = 12.dp)
        column.text(string(R.string.chat_created_at) + ": " + formatDateOnly(c.createdAt, localeOf(context)), Type.Subtitle, MATCH) {
            color { it.muted }
            pad(18.dp, 12.dp)
        }
    }

    private fun editAvatar(c: ChatResponse) = changeAvatar(c.avatarUrl != null,
        onJpeg = { bytes -> act { show(vm.api.uploadChatAvatarBytes(chatId, bytes, "avatar.jpg", "image/jpeg")) } },
        onGif = null,
        onDelete = { act { show(vm.api.deleteChatAvatar(chatId)) } })

    private fun manage(c: ChatResponse, p: ParticipantResponse) {
        val roles = if (c.type == "CHANNEL") listOf("OWNER", "ADMIN", "POSTER", "SUBSCRIBER") else listOf("OWNER", "MEMBER")
        app.overlays.show(Sheet(context, "${p.displayName} · @${p.username}", roles.map { r ->
            MenuItem(string(roleLabelRes(r)), checked = p.role == r) { if (p.role != r) act { show(vm.api.setParticipantRole(chatId, p.userId, r)) } }
        } + MenuItem(string(R.string.chat_remove_participant), R.drawable.ic_person_remove, danger = true) {
            app.overlays.confirm(context, string(R.string.chat_remove_participant), "${p.displayName} (@${p.username})", string(R.string.common_remove), danger = true) {
                act { vm.api.removeParticipant(chatId, p.userId); reload() }
            }
        }))
    }

    private fun addParticipant(c: ChatResponse) {
        var role = "SUBSCRIBER"
        lateinit var d: Dialog
        lateinit var results: LinearLayout
        val channel = c.type == "CHANNEL"
        d = Dialog(context, string(R.string.chat_add_participant), body = {
            val search = UserSearch(this@ChatInfoScreen, { results.removeAllViews() }, {}) { users, err ->
                results.removeAllViews()
                val fresh = users.filter { u -> c.participants.none { it.userId == u.id } }
                if (fresh.isEmpty()) results.text(err ?: string(R.string.search_users_no_results), Type.Preview, MATCH) { color { it.muted }; pad(4.dp, 12.dp) }
                for (u in fresh.take(20)) results.add(PersonRow(context, 40, 56)) {
                    setPadding(4.dp, 4.dp, 4.dp, 4.dp)
                    bind(u, vm, scope)
                    setOnClickListener {
                        d.dismiss()
                        act { vm.api.addParticipant(c.id, u.id, if (channel) role else null); reload() }
                    }
                }
            }
            searchField(string(R.string.search_users_hint)) { search.search(it) }.margins(0, 0, 0, 8.dp)
            if (channel) {
                val roles = listOf("SUBSCRIBER", "POSTER", "ADMIN")
                add(ChipRow(context, roles.map { string(roleLabelRes(it)) }, 0) { role = roles[it] })
            }
            results = vbox()
        }, buttons = listOf(string(R.string.common_close) to { true }))
        app.overlays.show(d)
    }
}

/** Все вложения чата отдельным экраном (телефон; на планшете — правая панель чата). */
class AttachmentsScreen(override val dest: Dest.Attachments) : AppScreen() {
    override fun build(): View {
        val v = AttachmentsView(this, { dest.chatId })
        v.reload()
        return page(string(R.string.redesign_attachments)) { add(v.view, MATCH, 0) { weight = 1f } }
    }
}

/** Редактирование своего профиля. */
class EditProfileScreen : AppScreen() {
    override val dest: Dest get() = Dest.EditProfile

    override fun build(): View {
        val avatar = AvatarView(context, 96.dp)
        lateinit var name: EditText
        lateinit var status: EditText
        lateinit var counter: TextView
        lateinit var username: TextView
        var busy = false
        fun act(block: suspend () -> Unit) {
            if (busy) return
            busy = true
            launch { try { block() } catch (e: Exception) { app.toast(apiErrorText(context, e)) } finally { busy = false } }
        }
        fun photo() = changeAvatar(vm.selfUser.value?.avatarUrl != null,
            onJpeg = { b -> act { vm.onProfileUpdated(vm.api.uploadAvatarBytes(b, "avatar.jpg", "image/jpeg")) } },
            onGif = { uri -> act { vm.onProfileUpdated(vm.api.uploadAvatarFromUri(uri)) } },
            onDelete = { act { vm.onProfileUpdated(vm.api.deleteAvatar()) } })
        fun save() {
            val n = name.text.toString().trim()
            if (n.isEmpty()) return
            act {
                vm.onProfileUpdated(vm.api.updateMe(n, status.text.toString()))
                app.toast(string(R.string.profile_saved))
                close()
            }
        }
        return settingsPage(string(R.string.profile_edit_title), ime = true, actions = {
            iconButton(R.drawable.ic_check, string(R.string.common_save), { it.link }) { hideKeyboard(it); save() }
        }) {
            vbox {
                gravity = Gravity.CENTER_HORIZONTAL
                add(avatar, 96.dp, 96.dp) { setOnClickListener { photo() } }
                text(string(R.string.profile_change_photo), Type.Tab) { color { it.link }; pad(16.dp, 14.dp); clickable(20f.dp) { photo() } }
            }
            name = labeledField(string(R.string.profile_name_field), fill = { it.bg }, maxLength = 100, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            status = labeledField(string(R.string.profile_status_text), hint = string(R.string.profile_status_hint), maxLength = 255, lines = 3, fill = { it.bg },
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { if (status0) counter.text = "${it.length} / 255" }
            counter = text("", Type.Subtitle, MATCH) { color { it.muted }; gravity = Gravity.END; pad(12.dp, 0) }
            status0 = true
            settingsGroup(null) { username = settingsRow("", "", string(R.string.profile_username_caption), onClick = null).label }
            var filled = false
            vm.selfUser.watch { u ->
                if (u == null) return@watch
                avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
                username.text = "@" + u.username
                // Поля заполняем один раз: обновление профиля с другого устройства не должно стирать набранное.
                if (!filled) { filled = true; name.setText(u.displayName); status.setText(u.statusText.orEmpty()) }
            }
        }
    }

    /** Поле статуса уже построено (счётчик создаётся после него). */
    private var status0 = false
}
