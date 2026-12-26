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
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.ChatMediaPane
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.prompt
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
            // #333: своё имя и фото для этого пользователя (видно только мне).
            if (userId != vm.selfUser.value?.id) iconButton(R.drawable.ic_edit, string(R.string.contact_edit), { it.text }) { editContact() }
            iconButton(R.drawable.ic_share, string(R.string.redesign_share_profile), { it.text }) { shareMenu() }
        }
        val scroll = ScrollView(context).apply { isFillViewport = true } // #582: вкладки вложений тянутся до низа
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
            addView(media, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = 16.dp })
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

    /** #333: переименовать, задать или убрать своё фото — видно только мне, на всех моих устройствах. */
    private fun editContact() {
        val u = user ?: return
        val items = ArrayList<ru.spiritus.android.ui.kit.MenuItem>()
        items += ru.spiritus.android.ui.kit.MenuItem(string(R.string.contact_rename), R.drawable.ic_edit) {
            app.overlays.prompt(context, string(R.string.contact_rename), u.displayName, confirm = string(R.string.common_save)) { name ->
                applyContact { vm.api.setContactName(userId, name) }
                true
            }
        }
        if (u.realDisplayName != null) items += ru.spiritus.android.ui.kit.MenuItem(string(R.string.contact_reset_name), R.drawable.ic_close) {
            applyContact { vm.api.setContactName(userId, null) }
        }
        items += ru.spiritus.android.ui.kit.MenuItem(string(R.string.contact_set_photo), R.drawable.ic_image) { pickContactPhoto() }
        items += ru.spiritus.android.ui.kit.MenuItem(string(R.string.contact_reset_photo), R.drawable.ic_trash) {
            applyContact { vm.api.resetContactAvatar(userId) }
        }
        app.overlays.show(ru.spiritus.android.ui.kit.Sheet(context, string(R.string.contact_edit_hint), items))
    }

    private fun applyContact(block: suspend () -> ru.spiritus.android.data.UserResponse) {
        launch {
            runCatching { block() }
                .onSuccess { user = it; render(); runCatching { vm.repo.refreshUser(userId) } }
                .onFailure { app.toast(apiErrorText(context, it)) }
        }
    }

    private fun pickContactPhoto() = app.launch(androidx.activity.result.contract.ActivityResultContracts.GetContent(), "image/*") { uri: android.net.Uri? ->
        uri ?: return@launch
        launch {
            val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()
            } ?: run { app.toast(string(R.string.common_error_generic)); return@launch }
            app.overlays.show(ru.spiritus.android.ui.widgets.CropDialog(context, bmp) { cropped ->
                launch {
                    val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        java.io.ByteArrayOutputStream().also { cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
                    }
                    applyContact { vm.api.setContactAvatar(userId, bytes) }
                }
            })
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
            u.nowPlaying != null -> string(R.string.now_playing_status, u.nowPlaying)
            u.online -> string(R.string.presence_online)
            u.lastSeenAt != null -> formatChatListTime(u.lastSeenAt, localeOf(context)).let { string(R.string.presence_last_seen, it) }
            else -> string(R.string.presence_offline)
        }
        info.removeAllViews()
        // #333: я переименовал пользователя — показываем и настоящее имя.
        u.realDisplayName?.let { infoRow(it, string(R.string.contact_real_name)) }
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

    /** #586: карточкой в чат Spiritus (основное) или ссылкой через системное «Поделиться». */
    private fun shareMenu() {
        val u = user ?: return
        app.overlays.choose(context, string(R.string.redesign_share_profile),
            listOf(string(R.string.contact_share_title), string(R.string.profile_share_link)), -1) { i ->
            if (i == 0) open(Dest.ContactShare(u.id)) else share()
        }
    }

    private fun share() {
        val u = user ?: return
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "@" + u.username) }, null))
    }

}
