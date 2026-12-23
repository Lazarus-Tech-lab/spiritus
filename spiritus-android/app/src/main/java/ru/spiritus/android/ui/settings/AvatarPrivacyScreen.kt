package ru.spiritus.android.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.AvatarPrivacyRequest
import ru.spiritus.android.data.AvatarPrivacyResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.CropDialog
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow
import java.io.ByteArrayOutputStream

/**
 * #332: «Кто видит фото профиля» — все или никто, исключения (пользователи — из личных чатов, участники групп и
 * каналов), публичное фото для тех, кому основное не видно. Изменения сохраняются сразу.
 */
class AvatarPrivacyScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.AvatarPrivacy
    override val titleRes: Int get() = R.string.privacy_avatar_title

    private var state: AvatarPrivacyResponse? = null
    private var chats: List<ChatResponse> = emptyList()
    private var loaded = false

    override fun content(col: LinearLayout) {
        if (!loaded) {
            loaded = true
            launch {
                runCatching { vm.api.avatarPrivacy() }.onSuccess { state = it }.onFailure { app.toast(apiErrorText(context, it)) }
                chats = runCatching { vm.api.chats(null, 200).items }.getOrDefault(emptyList())
                rebuild()
            }
        }
        val s = state ?: return
        val nobody = s.visibility == NOBODY
        col.settingsGroup(string(R.string.privacy_avatar_who)) {
            radio(string(R.string.privacy_everybody), !nobody) { save(s.copy(visibility = EVERYBODY)) }
            radio(string(R.string.privacy_nobody), nobody) { save(s.copy(visibility = NOBODY)) }
        }
        val users = if (nobody) s.allowUserIds else s.denyUserIds
        val chatIds = if (nobody) s.allowChatIds else s.denyChatIds
        col.settingsGroup(string(R.string.privacy_exceptions)) {
            val count = users.size + chatIds.size
            settingsRow(string(if (nobody) R.string.privacy_always_share else R.string.privacy_never_share),
                if (count == 0) string(R.string.privacy_add) else resources().getQuantityString(R.plurals.privacy_count, count, count)) { pickExceptions(s) }
            text(string(if (nobody) R.string.privacy_hint_nobody else R.string.privacy_hint_everybody), Type.Subtitle, MATCH) {
                color { it.muted }; pad(18.dp, 4.dp, 18.dp, 10.dp)
            }
        }
        col.settingsGroup(string(R.string.privacy_public_photo)) {
            val box = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; pad(18.dp, 8.dp, 18.dp, 8.dp) }
            val av = AvatarView(context, 56.dp)
            box.addView(av, LinearLayout.LayoutParams(56.dp, 56.dp))
            box.text(string(R.string.privacy_public_hint), Type.Subtitle) { color { it.muted }; margins(start = 14.dp); layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f) }
            addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
            val me = vm.selfUser.value
            av.set(me?.displayName ?: "", me?.id ?: "", s.publicPhotoUrl?.let { vm.api.absoluteUrl(it) }, scope)
            settingsRow(string(if (s.publicPhotoUrl == null) R.string.privacy_public_set else R.string.privacy_public_change)) { pickPublicPhoto() }
            if (s.publicPhotoUrl != null) settingsRow(string(R.string.privacy_public_delete), danger = true) {
                launch { runCatching { vm.api.deletePublicPhoto() }.onSuccess { state = it; rebuild() }.onFailure { app.toast(apiErrorText(context, it)) } }
            }
        }
    }

    private fun resources() = context.resources

    private fun save(s: AvatarPrivacyResponse) {
        state = s; rebuild()
        launch {
            runCatching {
                vm.api.setAvatarPrivacy(AvatarPrivacyRequest(s.visibility, s.allowUserIds, s.denyUserIds, s.allowChatIds, s.denyChatIds))
            }.onSuccess { state = it; rebuild() }.onFailure { app.toast(apiErrorText(context, it)) }
        }
    }

    /** Исключения: личные чаты — пользователь, группы и каналы — их участники. */
    private fun pickExceptions(s: AvatarPrivacyResponse) {
        val nobody = s.visibility == NOBODY
        val selfId = vm.selfUser.value?.id
        val selUsers = (if (nobody) s.allowUserIds else s.denyUserIds).toMutableSet()
        val selChats = (if (nobody) s.allowChatIds else s.denyChatIds).toMutableSet()
        data class Opt(val title: String, val userId: String?, val chatId: String?)
        val opts = chats.mapNotNull { c ->
            when (c.type) {
                "DIRECT" -> c.participants.firstOrNull { it.userId != selfId }?.let { Opt(it.displayName ?: it.username ?: "", it.userId, null) }
                "GROUP", "CHANNEL" -> Opt(c.title ?: "", null, c.id)
                else -> null
            }
        }
        app.overlays.show(object : Sheet(context, string(if (nobody) R.string.privacy_always_share else R.string.privacy_never_share)) {
            override fun buildBody(column: LinearLayout) {
                for (o in opts) {
                    column.switchRow(o.title + if (o.chatId != null) " · " + string(R.string.privacy_members) else "",
                        null, if (o.userId != null) o.userId in selUsers else o.chatId in selChats) { on ->
                        if (o.userId != null) { if (on) selUsers += o.userId else selUsers -= o.userId }
                        else if (o.chatId != null) { if (on) selChats += o.chatId else selChats -= o.chatId }
                    }
                }
                if (opts.isEmpty()) column.text(string(R.string.privacy_no_chats), Type.Subtitle, MATCH) { color { it.muted }; pad(22.dp, 8.dp, 22.dp, 8.dp) }
                val done = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; pad(16.dp, 12.dp, 16.dp, 0) }
                done.button(string(R.string.common_done)) {
                    dismiss()
                    save(if (nobody) s.copy(allowUserIds = selUsers.toList(), allowChatIds = selChats.toList())
                         else s.copy(denyUserIds = selUsers.toList(), denyChatIds = selChats.toList()))
                }
                column.addView(done, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        })
    }

    private fun pickPublicPhoto() = app.launch(ActivityResultContracts.GetContent(), "image/*") { uri: Uri? ->
        uri ?: return@launch
        launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull() }
                ?: run { app.toast(string(R.string.common_error_generic)); return@launch }
            app.overlays.show(CropDialog(context, bmp) { cropped ->
                launch {
                    val bytes = withContext(Dispatchers.IO) { ByteArrayOutputStream().also { cropped.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray() }
                    runCatching { vm.api.uploadPublicPhoto(bytes) }.onSuccess { state = it; rebuild() }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                }
            })
        }
    }

    companion object {
        const val EVERYBODY = "EVERYBODY"
        const val NOBODY = "NOBODY"
    }
}
