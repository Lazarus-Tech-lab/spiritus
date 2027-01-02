package ru.spiritus.android.ui.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.ui.restrictedLabel
import ru.spiritus.android.ui.chat.showMediaViewer
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.ChatMediaPane
import ru.spiritus.android.ui.chats.chatTitle
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.formatDateOnly
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.newchat.roleLabel
import ru.spiritus.android.ui.openFile
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.CropDialog
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.switchRow
import ru.spiritus.android.ui.widgets.topBar
import java.io.ByteArrayOutputStream

/**
 * «О чате» для групп и каналов (перенос `ChatInfoScreen`): аватарка и описание (#82, правит владелец),
 * комментарии в канале, участники с ролями (добавить, сменить роль, убрать), дата создания, вложения.
 */
class ChatInfoScreen(private val chatId: String) : AppScreen() {
    override val dest: Dest get() = Dest.ChatInfo(chatId)
    private var chat: ChatResponse? = null
    private val avatar by lazy { AvatarView(context, 96.dp) }
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var content: LinearLayout
    private lateinit var media: ChatMediaPane

    private val selfId get() = vm.selfUser.value?.id
    private val canManage get() = chat?.role == "OWNER" && (chat?.type == "GROUP" || chat?.type == "CHANNEL")

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(R.string.chat_info), onBack = { close() }) {
            iconButton(R.drawable.ic_search, string(R.string.redesign_search_in_chat), { it.text }) { open(Dest.SearchInChat(chatId)) }
        }
        val scroll = ScrollView(context).apply { isFillViewport = true } // #582: вкладки вложений тянутся до низа
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        scroll.addView(context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            pad(12.dp, 16.dp, 12.dp, 24.dp)
            insetsPadding(bottom = true)
            add(avatar, 96.dp, 96.dp) { clickable(48f.dp) { if (canManage) avatarMenu() } }
            title = text(null, Type.Screen) { gravity = Gravity.CENTER; margins(top = 12.dp) }
            subtitle = text(null, Type.Preview) { gravity = Gravity.CENTER; color { it.muted }; margins(top = 4.dp) }
            content = vbox(MATCH, WRAP) { margins(top = 16.dp) }
            media = ChatMediaPane(context, vm, scope,
                onOpenImage = { a, all -> showMediaViewer(all, a, null) },
                onOpenFile = { a -> launch { runCatching { openFile(context, downloadPossiblyDecrypted(context, vm, a.id, a.fileName.ifBlank { a.id }, null), a.contentType) } } })
            media.themed { p -> background = roundRect(p.bg, 20f.dp) }
            addView(media, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = 12.dp })
        })
    }

    private var started = false
    override fun onShown() {
        if (!started) {
            started = true
            media.setChat(chatId)
        }
        launch {
            vm.repo.cachedChatInfo(chatId)?.let { if (chat == null) { chat = it; render() } }
            runCatching { vm.api.chat(chatId) }.onSuccess { chat = it; render() }.onFailure { if (chat == null) app.toast(apiErrorText(context, it)) }
        }
    }

    private fun render() {
        val c = chat ?: return
        val t = chatTitle(context, c, selfId)
        avatar.set(t, c.id, Images.versioned(c.avatarUrl?.let { vm.api.absoluteUrl(it) }, c.updatedAt), scope)
        title.text = t
        subtitle.text = when (c.type) {
            "GROUP" -> string(R.string.chat_group_members, c.participants.size)
            "CHANNEL" -> string(R.string.chat_channel_subscribers)
            "SECRET" -> string(R.string.secret_hint_expires)
            else -> ""
        }
        content.removeAllViews()
        // Описание (#82).
        content.settingsGroup(string(R.string.chat_profile_description)) {
            text(c.description?.takeIf { it.isNotBlank() } ?: string(R.string.chat_profile_no_description), Type.Body, MATCH) {
                pad(18.dp, 6.dp, 18.dp, 8.dp)
                if (c.description.isNullOrBlank()) color { it.muted }
            }
            if (canManage) text(string(R.string.chat_profile_edit), Type.Tab) {
                color { it.link }; pad(18.dp, 8.dp, 18.dp, 10.dp)
                clickable(8f.dp) { editDescription() }
            }
        }
        if (c.type == "CHANNEL" && canManage) content.settingsGroup(null) {
            switchRow(string(R.string.chat_allow_comments), string(R.string.chat_allow_comments_desc), c.allowComments) { v ->
                launch { runCatching { vm.api.updateChannelSettings(chatId, v) }.onSuccess { chat = it }.onFailure { app.toast(apiErrorText(context, it)) } }
            }
        }
        // #424: режим тем (форум) — GROUP, OWNER/ADMIN
        if (c.type == "GROUP" && (c.role == "OWNER" || c.role == "ADMIN")) content.settingsGroup(null) {
            var sw: android.widget.CompoundButton? = null
            var reverting = false
            sw = switchRow(string(R.string.topics_switch), string(R.string.topics_switch_desc), c.forum) { v ->
                if (reverting) return@switchRow
                launch {
                    runCatching { vm.api.setForum(chatId, v) }
                        .onSuccess { chat = it }
                        .onFailure {
                            app.toast(apiErrorText(context, it))
                            // явный откат: chat не менялся, StateProperty изменения не заметит
                            reverting = true; sw?.isChecked = !v; reverting = false
                        }
                }
            }
        }
        // #405: фон чата от администратора — можно отключить у себя
        if (c.wallpaper != null) content.settingsGroup(null) {
            switchRow(string(R.string.bg_show_chat_wallpaper), string(R.string.bg_show_chat_wallpaper_desc), !c.wallpaperHidden) { v ->
                launch {
                    runCatching { vm.api.setChatWallpaperHidden(chatId, !v) }
                        .onSuccess { chat = c.copy(wallpaperHidden = !v) }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                }
            }
        }
        // #30: ссылки-приглашения (владелец)
        if (canManage) content.settingsGroup(null) {
            hbox {
                minimumHeight = 52.dp
                pad(18.dp, 0, 18.dp, 0)
                icon(R.drawable.ic_link, 22.dp, { it.link })
                text(string(R.string.invite_links_item), Type.Body) { color { it.link }; margins(start = 16.dp) }
                clickable { open(Dest.InviteLinks(chatId)) }
            }
        }
        // Участники.
        content.settingsGroup(string(R.string.chat_participants)) {
            if (canManage) hbox {
                minimumHeight = 52.dp
                pad(18.dp, 0, 18.dp, 0)
                icon(R.drawable.ic_person_add, 22.dp, { it.link })
                text(string(R.string.chat_add_participant), Type.Body) { color { it.link }; margins(start = 16.dp) }
                clickable { addParticipant() }
            }
            for (p in c.participants.sortedWith(compareBy<ParticipantResponse> { roleOrder(it.role) }.thenBy { it.displayName.lowercase() })) participantRow(this, p)
        }
        c.createdAt?.let { content.text(string(R.string.chat_created_at) + ": " + formatDateOnly(it, localeOf(context)), Type.Subtitle, MATCH) { color { it.muted }; gravity = Gravity.CENTER; pad(0, 12.dp, 0, 0) } }
        for (i in 1 until content.childCount) (content.getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = 12.dp
        Theme.apply(content)
    }

    private fun roleOrder(r: String?) = when (r) { "OWNER" -> 0; "ADMIN" -> 1; "POSTER" -> 2; else -> 3 }

    private fun participantRow(parent: LinearLayout, p: ParticipantResponse) = parent.hbox {
        minimumHeight = 60.dp
        pad(18.dp, 4.dp, 18.dp, 4.dp)
        val av = AvatarView(context, 44.dp)
        add(av, 44.dp, 44.dp)
        av.set(p.displayName, p.userId, Images.versioned(p.avatarUrl?.let { vm.api.absoluteUrl(it) }, p.updatedAt), scope)
        av.setOnline(p.online)
        vbox(0, WRAP) {
            weight = 1f; margins(start = 12.dp)
            text(p.displayName, Type.RowTitle) { singleLine() }
            text("@${p.username}" + if (p.online) " · " + string(R.string.presence_online) else "", Type.Subtitle) { color { it.muted }; singleLine() }
            p.restrictions?.let { r -> text(restrictedLabel(context, r), Type.Caption) { color { it.muted }; singleLine() } }
        }
        text(string(roleLabel(p.role)), Type.Caption) { color { it.muted } }
        clickable { if (p.userId != selfId) open(Dest.UserProfile(p.userId)) }
        setOnLongClickListener { if (canManage && p.userId != selfId) participantMenu(p); true }
    }

    private fun participantMenu(p: ParticipantResponse) {
        val roles = if (chat?.type == "CHANNEL") listOf("OWNER", "ADMIN", "SUBSCRIBER") else listOf("OWNER", "MEMBER")
        val items = roles.map { r -> MenuItem(string(roleLabel(r)), checked = p.role == r) {
            launch { runCatching { vm.api.setParticipantRole(chatId, p.userId, r) }.onSuccess { chat = it; render() }.onFailure { app.toast(apiErrorText(context, it)) } }
        } } + MenuItem(string(R.string.chat_remove_participant), R.drawable.ic_person_remove, danger = true) {
            app.overlays.confirm(context, string(R.string.chat_remove_participant), p.displayName, string(R.string.common_delete), danger = true) {
                launch { runCatching { vm.api.removeParticipant(chatId, p.userId) }.onSuccess { chat = runCatching { vm.api.chat(chatId) }.getOrNull() ?: chat; render() }.onFailure { app.toast(apiErrorText(context, it)) } }
            }
        }
        app.overlays.show(Sheet(context, p.displayName, items))
    }

    private fun editDescription() {
        app.overlays.prompt(context, string(R.string.chat_profile_description), chat?.description.orEmpty(), string(R.string.chat_profile_description_hint), string(R.string.common_save)) { t ->
            launch {
                runCatching { vm.api.updateChatProfile(chatId, t.trim()) }.onSuccess { chat = it; render(); app.toast(string(R.string.chat_profile_saved)) }
                    .onFailure { app.toast(apiErrorText(context, it)) }
            }
            true
        }
    }

    /** Добавить участника: поиск людей в диалоге, тап — добавить (в канале — подписчиком). */
    private fun addParticipant() {
        lateinit var dialog: Dialog
        lateinit var results: LinearLayout
        var job: Job? = null
        val isChannel = chat?.type == "CHANNEL"
        var role = "SUBSCRIBER"
        dialog = Dialog(context, string(R.string.chat_add_participant), body = {
            if (isChannel) {
                // #53: роль — сегмент на всю ширину (Подписчик / Админ)
                val seg = hbox { margins(bottom = 8.dp) }
                val tabs = mutableListOf<Pair<String, android.widget.TextView>>()
                fun paint() { for ((r, t) in tabs) {
                    val on = r == role
                    t.setTextColor(if (on) Theme.palette.link else Theme.palette.muted)
                    t.background = roundRect(if (on) Theme.palette.soft else 0, 10f.dp, Theme.palette.line, 1.dp)
                } }
                for (r in listOf("SUBSCRIBER", "ADMIN")) seg.apply {
                    val t = text(string(roleLabel(r)), Type.CaptionBold) {
                        pad(12.dp, 10.dp); gravity = android.view.Gravity.CENTER; singleLine()
                        clickable(10f.dp) { role = r; paint() }
                    }
                    (t.layoutParams as? LinearLayout.LayoutParams)?.let { it.width = 0; it.weight = 1f; it.marginEnd = 6.dp; t.layoutParams = it }
                    tabs += r to t
                }
                paint()
            }
            val field = add(textField(context, string(R.string.search_users_hint)), MATCH, 48.dp)
            results = vbox { margins(top = 8.dp) }
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable) {
                    job?.cancel()
                    val q = e.toString().trim().removePrefix("@")
                    if (q.isBlank()) { results.removeAllViews(); return }
                    job = launch {
                        delay(300)
                        val members = chat?.participants?.map { it.userId }.orEmpty().toSet()
                        val users = runCatching { vm.api.searchUsers(q) }.getOrDefault(emptyList()).filter { it.id !in members }
                        results.removeAllViews()
                        for (u in users.take(8)) results.hbox {
                            minimumHeight = 52.dp
                            val av = AvatarView(context, 36.dp)
                            add(av, 36.dp, 36.dp)
                            av.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
                            vbox(0, WRAP) { weight = 1f; margins(start = 10.dp); text(u.displayName, Type.Tab) { singleLine() }; text("@${u.username}", Type.Subtitle) { color { it.muted } } }
                            clickable(10f.dp) {
                                dialog.dismiss()
                                launch {
                                    runCatching { vm.api.addParticipant(chatId, u.id, if (isChannel) role else null) }
                                        .onSuccess { app.toast(string(R.string.chat_invite_sent)) }.onFailure { app.toast(apiErrorText(context, it)) }
                                }
                            }
                        }
                        Theme.apply(results)
                    }
                }
            })
        }, buttons = listOf(string(R.string.common_cancel) to { true }))
        app.overlays.show(dialog)
    }

    private fun avatarMenu() {
        val items = mutableListOf(
            MenuItem(string(R.string.attach_gallery), R.drawable.ic_image) {
                app.launch(ActivityResultContracts.PickVisualMedia(), PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) { uri -> uri?.let { cropFrom(it) } }
            },
        )
        if (chat?.avatarUrl != null) items += MenuItem(string(R.string.common_delete), R.drawable.ic_trash, danger = true) {
            launch { runCatching { vm.api.deleteChatAvatar(chatId) }.onSuccess { chat = it; render() }.onFailure { app.toast(apiErrorText(context, it)) } }
        }
        app.overlays.show(Sheet(context, string(R.string.chat_profile_change_avatar), items))
    }

    private fun cropFrom(uri: Uri) = launch {
        val bmp = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull() } ?: return@launch
        app.overlays.show(CropDialog(context, bmp) { cropped -> upload(cropped) })
    }

    private fun upload(b: Bitmap) = launch {
        val bytes = withContext(Dispatchers.IO) { ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray() }
        runCatching { vm.api.uploadChatAvatarBytes(chatId, bytes, "avatar.jpg", "image/jpeg") }.onSuccess { chat = it; render() }.onFailure { app.toast(apiErrorText(context, it)) }
    }
}
