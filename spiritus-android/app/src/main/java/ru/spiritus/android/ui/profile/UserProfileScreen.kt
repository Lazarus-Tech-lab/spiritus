package ru.spiritus.android.ui.profile

import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.data.CreateChatRequest
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.chat.showMediaViewer
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.ChatMediaPane
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.openFile
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.topBar

/**
 * Профиль собеседника (перенос `UserProfileScreen`, по образцу профиля макета §2.15): аватар 112,
 * имя, «в сети / был», кнопки «Написать», «Секретный», «Поиск в чате», сведения и вложения
 * общего чата (Медиа / Файлы / Ссылки). Чат не создаётся, пока не нажали «Написать» (#57).
 */
class UserProfileScreen(private val userId: String) : AppScreen() {
    override val dest: Dest get() = Dest.UserProfile(userId)
    private var user: UserResponse? = null
    private var directChatId: String? = null
    private val avatar by lazy { AvatarView(context, 112.dp) }
    private lateinit var name: TextView
    private lateinit var status: TextView
    private lateinit var info: LinearLayout
    private lateinit var media: ChatMediaPane

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar("", onBack = { close() }) {
            iconButton(R.drawable.ic_share, string(R.string.redesign_share_profile), { it.text }) { share() }
        }
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        scroll.addView(context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            pad(16.dp, 16.dp, 16.dp, 24.dp)
            insetsPadding(bottom = true)
            add(avatar, 112.dp, 112.dp)
            name = text(null, Type.Screen) { gravity = Gravity.CENTER; margins(top = 12.dp) }
            status = text(null, Type.Preview) { gravity = Gravity.CENTER; color { it.muted }; margins(top = 4.dp) }
            hbox {
                margins(top = 20.dp)
                action(this, R.drawable.ic_chats, string(R.string.profile_chat_short)) { openChat() }
                action(this, R.drawable.ic_lock, string(R.string.secret_start)) { openSecret() }
                action(this, R.drawable.ic_search, string(R.string.redesign_search_in_chat)) { withDirect { open(Dest.SearchInChat(it)) } }
            }
            info = vbox(MATCH, WRAP) {
                margins(top = 16.dp)
                pad(0, 6.dp, 0, 6.dp)
                themed { p -> background = roundRect(p.bg, 20f.dp) }
            }
            media = ChatMediaPane(context, vm, scope,
                onOpenImage = { a, all -> showMediaViewer(all, a, null) },
                onOpenFile = { a -> launch { runCatching { openFile(context, downloadPossiblyDecrypted(context, vm, a.id, a.fileName.ifBlank { a.id }, null), a.contentType) } } })
            addView(media, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 16.dp })
            media.themed { p -> background = roundRect(p.bg, 20f.dp) }
        })
    }

    private fun action(parent: LinearLayout, icon: Int, label: String, onClick: () -> Unit) = parent.vbox(0, WRAP) {
        weight = 1f
        gravity = Gravity.CENTER
        pad(4.dp, 10.dp, 4.dp, 10.dp)
        margins(start = 4.dp, end = 4.dp)
        themed { p -> background = roundRect(p.bg, 16f.dp) }
        add(android.widget.FrameLayout(context), 40.dp, 40.dp) {
            themed { p -> background = oval(p.soft) }
            icon(icon, 22.dp, { it.link }) { (layoutParams as android.widget.FrameLayout.LayoutParams).gravity = Gravity.CENTER }
        }
        text(label, Type.CaptionBold) { color { it.link }; margins(top = 6.dp); gravity = Gravity.CENTER }
        clickable(16f.dp) { onClick() }
    }

    private var started = false
    override fun onShown() {
        if (started) return
        started = true
        launch {
            vm.repo.cachedUser(userId)?.let { user = it; render() }
            runCatching { vm.repo.refreshUser(userId) }.onSuccess { user = it; render() }
                .onFailure { if (user == null) app.toast(apiErrorText(context, it)) }
            // Существующий DIRECT без создания (#57) — для вложений и поиска.
            directChatId = runCatching { vm.repo.cachedChats() }.getOrDefault(emptyList())
                .firstOrNull { c -> c.type == "DIRECT" && c.participants.any { it.userId == userId } }?.id
                ?: runCatching { vm.api.chats(null, 200).items.firstOrNull { c -> c.type == "DIRECT" && c.participants.any { it.userId == userId } }?.id }.getOrNull()
            media.setChat(directChatId)
        }
    }

    private fun render() {
        val u = user ?: return
        avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
        avatar.setOnline(u.online)
        // #331: тап по аватарке — история фото.
        avatar.setOnClickListener(if (u.avatarUrl == null) null else View.OnClickListener { showPhotoHistory(u.id, own = u.id == vm.selfUser.value?.id) })
        name.text = u.displayName
        status.text = when {
            u.online -> string(R.string.presence_online)
            u.lastSeenAt != null -> formatChatListTime(u.lastSeenAt, localeOf(context)).let { string(R.string.presence_last_seen, it) }
            else -> string(R.string.presence_offline)
        }
        info.removeAllViews()
        infoRow("@" + u.username, string(R.string.profile_username_caption))
        u.statusText?.takeIf { it.isNotBlank() }?.let { infoRow(it, string(R.string.profile_about_caption)) }
        ru.spiritus.android.ui.kit.Theme.apply(info)
    }

    private fun infoRow(value: String, caption: String) = info.vbox {
        pad(20.dp, 8.dp, 20.dp, 8.dp)
        text(value, Type.Body)
        text(caption, Type.Subtitle) { color { it.muted } }
    }

    private fun withDirect(then: (String) -> Unit) {
        launch {
            try {
                val id = directChatId ?: vm.api.createChat(CreateChatRequest(type = "DIRECT", participantIds = listOf(userId))).id.also { directChatId = it }
                then(id)
            } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
        }
    }

    private fun openChat() = withDirect { app.replaceRoot(Dest.Chat(it)) }

    private fun openSecret() = launch {
        try {
            val chat = vm.api.createChat(CreateChatRequest(type = "SECRET", participantIds = listOf(userId)))
            app.replaceRoot(Dest.Chat(chat.id))
        } catch (e: Exception) { app.toast(apiErrorText(context, e)) }
    }

    private fun share() {
        val u = user ?: return
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "@" + u.username) }, null))
    }

}
