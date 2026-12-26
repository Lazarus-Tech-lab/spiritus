package ru.spiritus.android.ui.home

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.CallKind
import ru.spiritus.android.ui.callKind
import ru.spiritus.android.core.encodeQr
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.profile.showPhotoHistory
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.PopupMenu
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.layoutGravity
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.prompt
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow

/**
 * Раздел «Профиль» по макету #253 (§2.15): аватар 112, имя, «@ник · статус», карточка
 * «Редактировать профиль / Избранное / Активные сессии». На телефоне — тот же макет во всю ширину.
 */
class ProfilePane(private val owner: AppScreen, private val tablet: Boolean) {
    private val ctx = owner.context
    private val vm = owner.vm
    private val avatar = AvatarView(ctx, 112.dp)
    private lateinit var name: TextView
    private lateinit var sub: TextView
    private var callsRow: ru.spiritus.android.ui.widgets.SettingsRowView? = null
    private var accountsBox: LinearLayout? = null
    private var contactsBox: LinearLayout? = null

    val view: View = object : ScrollView(ctx) {
        // #612: вкладка/панель снова видна (вернулись с «Контактов», телефон и планшет) — обновить ленту.
        override fun onVisibilityAggregated(isVisible: Boolean) {
            super.onVisibilityAggregated(isVisible)
            if (isVisible && bound) refresh()
        }
    }.apply {
        bg { it.surf }
        isFillViewport = true
        addView(ctx.frame {
            insetsPadding(top = true)
            vbox(MATCH, WRAP) {
                gravity = Gravity.CENTER_HORIZONTAL
                pad(16.dp, if (tablet) 80.dp else 48.dp, 16.dp, 24.dp)
                add(avatar, 112.dp, 112.dp) {
                    contentDescription = ctx.getString(R.string.profile_edit_title)
                    // #331: тап — история фото (листание до прошлых); без фото — редактирование профиля.
                    clickable(56f.dp) {
                        val me = vm.selfUser.value
                        if (me?.avatarUrl == null) owner.open(Dest.EditProfile)
                        else owner.showPhotoHistory(me.id, own = true, onEdit = { owner.open(Dest.EditProfile) }, onEmpty = { owner.open(Dest.EditProfile) })
                    }
                }
                name = text("", Type.Screen) { margins(top = 12.dp); gravity = Gravity.CENTER }
                sub = text("", Type.Preview) {
                    color { it.muted }
                    gravity = Gravity.CENTER
                    margins(top = 6.dp)
                    clickable(8f.dp) { editStatus() }
                }
                val cardWidth = if (tablet) 520.dp else MATCH
                // #585: аккаунты на виду — список с переключением по тапу (механизм #492) и «Добавить аккаунт».
                accountsBox = vbox(cardWidth, WRAP) { margins(top = 24.dp) }
                val card = settingsGroup(null) {
                    settingsRow(ctx.getString(R.string.redesign_profile_edit), iconRes = R.drawable.ic_edit) { owner.open(Dest.EditProfile) }
                    settingsRow(ctx.getString(R.string.contacts_title), iconRes = R.drawable.ic_contacts) { owner.open(Dest.Contacts) }
                    settingsRow(ctx.getString(R.string.chat_saved_messages), iconRes = R.drawable.ic_bookmark) { openSaved() }
                    // #528: история звонков (раньше — вкладка); справа — число пропущенных на первой странице.
                    callsRow = settingsRow(ctx.getString(R.string.calls_title), iconRes = R.drawable.ic_call) { owner.open(Dest.Calls) }
                    settingsRow(ctx.getString(R.string.accounts_manage), iconRes = R.drawable.ic_person) { owner.open(Dest.Accounts) }
                    settingsRow(ctx.getString(R.string.settings_sessions), iconRes = R.drawable.ic_devices) { owner.open(Dest.Sessions) }
                    settingsRow(ctx.getString(R.string.profile_logout), iconRes = R.drawable.ic_logout, danger = true) { confirmLogout() }
                }
                card.layoutParams = LinearLayout.LayoutParams(cardWidth, WRAP).apply { topMargin = 16.dp }
                // #585: контакты — горизонтальная лента под кнопками.
                contactsBox = vbox(cardWidth, WRAP) { margins(top = 16.dp); visibility = View.GONE }
            }
            iconButton(R.drawable.ic_more, ctx.getString(R.string.redesign_more), { it.text }) { v -> showMenu(v) }.apply {
                layoutGravity = Gravity.TOP or Gravity.END
                margins(top = 4.dp, end = 4.dp)
            }
        }, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
    }

    fun bind() {
        with(owner) {
            vm.selfUser.watch { render(it) }
            // #612: один наблюдатель на список, активный аккаунт и вошедшего — блок пересобирается один раз.
            kotlinx.coroutines.flow.combine(vm.accountsList, vm.activeAccountId, vm.selfUser) { _, _, _ -> }
                .watch { renderAccounts() }
        }
        bound = true
        refresh()
    }

    private var bound = false

    /** #612: обновить счётчик пропущенных и ленту контактов (возврат на вкладку / после экрана «Контакты»). */
    fun refresh() {
        refreshMissed()
        loadContacts()
    }

    /** #585: блок «Аккаунты»: аватар, имя, сервер, активный отмечен + «Добавить аккаунт». */
    private fun renderAccounts() {
        val box = accountsBox ?: return
        box.removeAllViews()
        val activeId = currentAccountId(vm)
        val list = vm.accountsList.value
        box.settingsGroup(ctx.getString(R.string.accounts_title)) {
            if (list.isEmpty()) accountsEmptyHint()
            for (a in list) accountRow(owner, a, a.id == activeId)
            settingsRow(ctx.getString(R.string.accounts_add), iconRes = R.drawable.ic_person_add) { vm.beginAddAccount() }
        }
        ru.spiritus.android.ui.kit.Theme.apply(box)
    }

    /** #585: лента контактов (до [CONTACTS_LIMIT]) с «Все» → экран «Контакты»; пусто/сбой — лента скрыта. */
    private fun loadContacts() {
        owner.launch {
            val items = runCatching { vm.api.contacts(null, CONTACTS_LIMIT).items }.getOrNull().orEmpty()
            val box = contactsBox ?: return@launch
            box.removeAllViews()
            box.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            if (items.isEmpty()) return@launch
            box.hbox {
                pad(4.dp, 0, 4.dp, 4.dp)
                text(ctx.getString(R.string.contacts_title), Type.Section) { color { it.link }; weight = 1f }
                text(ctx.getString(R.string.contacts_all), Type.Section) {
                    color { it.link }
                    pad(8.dp, 4.dp, 8.dp, 4.dp)
                    clickable(8f.dp) { owner.open(Dest.Contacts) }
                }
            }
            val scroll = android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
            val strip = ctx.hbox {
                for (u in items) {
                    vbox(72.dp, WRAP) {
                        gravity = Gravity.CENTER_HORIZONTAL
                        pad(4.dp, 6.dp, 4.dp, 6.dp)
                        val av = AvatarView(ctx, 56.dp)
                        av.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), owner.scope)
                        add(av, 56.dp, 56.dp)
                        text(u.displayName, Type.Caption, MATCH) {
                            gravity = Gravity.CENTER
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            margins(top = 4.dp)
                        }
                        contentDescription = u.displayName
                        clickable(12f.dp) { owner.open(Dest.UserProfile(u.id)) }
                    }
                }
            }
            scroll.addView(strip)
            box.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))
            ru.spiritus.android.ui.kit.Theme.apply(box)
        }
    }

    /** #528: счётчик пропущенных рядом со строкой «Звонки» (по первой странице истории; сбой — без счётчика). */
    fun refreshMissed() {
        owner.launch {
            val n = runCatching { vm.api.callHistory(null).items.count { callKind(it) == CallKind.MISSED } }.getOrDefault(0)
            callsRow?.setValue(if (n > 0) n.toString() else null)
        }
    }

    private fun render(u: UserResponse?) {
        if (u == null) return
        avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), owner.scope)
        name.text = u.displayName
        sub.text = buildString {
            append("@").append(u.username)
            val status = u.statusText?.takeIf { it.isNotBlank() }
            append(" · ").append(status ?: ctx.getString(R.string.redesign_status_empty))
        }
    }

    private fun showMenu(anchor: View) {
        val loc = IntArray(2).also { anchor.getLocationInWindow(it) }
        owner.app.overlays.show(PopupMenu(ctx, loc[0] - 200.dp, loc[1] + anchor.height, listOf(
            MenuItem(ctx.getString(R.string.profile_share_qr), R.drawable.ic_qr) { showQr() },
            MenuItem(ctx.getString(R.string.contact_share_title), R.drawable.ic_share) { vm.selfUser.value?.let { owner.open(Dest.ContactShare(it.id)) } },
            MenuItem(ctx.getString(R.string.profile_share_link), R.drawable.ic_share) { shareProfile() },
            MenuItem(ctx.getString(R.string.profile_status_text), R.drawable.ic_edit) { editStatus() },
        )))
    }

    private fun editStatus() {
        val u = vm.selfUser.value ?: return
        owner.app.overlays.prompt(ctx, ctx.getString(R.string.profile_status_text), u.statusText.orEmpty(),
            ctx.getString(R.string.profile_status_hint), ctx.getString(R.string.common_save)) { text ->
            owner.launch {
                try {
                    vm.onProfileUpdated(vm.api.updateMe(null, text.take(255)))
                    owner.app.toast(ctx.getString(R.string.profile_saved))
                } catch (e: Exception) {
                    owner.app.toast(apiErrorText(ctx, e))
                }
            }
            true
        }
    }

    private fun linkText(u: UserResponse) = "@${u.username}" + (vm.currentServer.value?.let { " · " + it.hostLabel() } ?: "")

    private fun shareProfile() {
        val u = vm.selfUser.value ?: return
        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, linkText(u))
        }, null))
    }

    private fun showQr() {
        val u = vm.selfUser.value ?: return
        val text = linkText(u)
        val bmp = runCatching { encodeQr(text, 640) }.getOrNull() ?: return
        owner.app.overlays.show(Dialog(ctx, ctx.getString(R.string.profile_share_qr), text, body = {
            add(ImageView(ctx).apply { setImageBitmap(bmp); setBackgroundColor(0xFFFFFFFF.toInt()); setPadding(12.dp, 12.dp, 12.dp, 12.dp) }, 260.dp, 260.dp) {
                layoutGravity = Gravity.CENTER_HORIZONTAL
            }
        }, buttons = listOf(ctx.getString(R.string.common_close) to { true })))
    }

    private fun confirmLogout() {
        owner.app.overlays.confirm(ctx, ctx.getString(R.string.profile_logout), ctx.getString(R.string.profile_logout_confirm),
            ctx.getString(R.string.profile_logout), danger = true) {
            owner.launch { vm.logout() }
        }
    }

    /** «Избранное» — чат типа SELF; ищем в первых страницах списка. */
    private fun openSaved() {
        owner.launch {
            val id = findSavedChatId(vm)
            if (id != null) owner.open(Dest.Chat(id))
        }
    }
}

suspend fun findSavedChatId(vm: ru.spiritus.android.ui.MainViewModel): String? = runCatching {
    var cursor: String? = null
    var pages = 0
    while (pages < 3) {
        val page = vm.api.chats(cursor, 50)
        page.items.firstOrNull { it.type == "SELF" }?.let { return@runCatching it.id }
        cursor = page.nextCursor ?: break
        pages++
    }
    null
}.getOrNull()



/** #585: сколько контактов показывать в ленте профиля. */
private const val CONTACTS_LIMIT = 12
