package ru.spiritus.android.legacy

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.legacy.theme.SpiritusTheme
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.kit.Overlay

/**
 * Временный мост (#253): диалоги чата, ещё живущие на Compose. Compose-диалог рисует своё окно,
 * сам слой прозрачный и касаний не берёт; закрытие диалога закрывает слой.
 */
@SuppressLint("ViewConstructor")
class LegacyDialog(context: Context, private val vm: MainViewModel, private val content: @Composable (dismiss: () -> Unit) -> Unit) : Overlay(context) {
    override val cancelable: Boolean get() = false

    override fun buildContent(): View = ComposeView(context).apply {
        setContent { LegacyDialogTheme(vm) { content { dismiss() } } }
    }

    override fun contentParams() = FrameLayout.LayoutParams(0, 0)

    override fun animateIn() {
        view.background = null
        view.isClickable = false
        view.setOnClickListener(null)
    }
}

@Composable
private fun LegacyDialogTheme(vm: MainViewModel, content: @Composable () -> Unit) {
    val palette by vm.themePalette.collectAsState()
    val mode by vm.themeMode.collectAsState()
    val night by vm.nightSchedule.collectAsState()
    val scale by vm.textScale.collectAsState()
    SpiritusTheme(palette, mode, night.first, night.second, scale, content)
}

/** Панель эмодзи/стикеров/GIF под полем ввода (пока на Compose). */
fun legacyMessagePanel(
    context: Context,
    vm: MainViewModel,
    onEmoji: (String) -> Unit,
    onSticker: (String) -> Unit,
    onOpenPack: (String) -> Unit,
): View = ComposeView(context).apply {
    setContent {
        LegacyDialogTheme(vm) {
            MessagePanel(vm = vm, onEmojiPick = onEmoji, onStickerPick = { _, id -> onSticker(id) }, onOpenStickerPack = onOpenPack)
        }
    }
}

fun legacyEditMessage(context: Context, vm: MainViewModel, msg: MessageResponse, onSave: (String) -> Unit) =
    LegacyDialog(context, vm) { dismiss -> EditMessageDialog(msg, onDismiss = dismiss) { body -> dismiss(); onSave(body) } }

fun legacyReadReceipts(context: Context, vm: MainViewModel, chatId: String, msg: MessageResponse) =
    LegacyDialog(context, vm) { dismiss -> ReadReceiptsDialog(vm, chatId, msg, onDismiss = dismiss) }

fun legacyReactionUsers(context: Context, vm: MainViewModel, chatId: String, msg: MessageResponse, emoji: String?, onOpenUser: (String) -> Unit) =
    LegacyDialog(context, vm) { dismiss ->
        ReactionUsersSheet(vm = vm, chatId = chatId, msg = msg, initialEmoji = emoji, onDismiss = dismiss, onOpenProfile = { dismiss(); onOpenUser(it) })
    }

fun legacyMediaViewer(context: Context, vm: MainViewModel, images: List<AttachmentResponse>, initial: AttachmentResponse, secretKey: ByteArray?, onMessage: (String) -> Unit) =
    LegacyDialog(context, vm) { dismiss -> MediaViewer(vm = vm, images = images, initial = initial, secretKey = secretKey, onDismiss = dismiss, onMessage = onMessage) }

fun legacyStickerPack(context: Context, vm: MainViewModel, packId: String, onSend: ((String) -> Unit)?, onOpenFull: () -> Unit) =
    LegacyDialog(context, vm) { dismiss ->
        StickerPackSheet(vm = vm, packId = packId, onDismiss = dismiss,
            onSendSticker = onSend?.let { send -> { id: String -> dismiss(); send(id) } },
            onOpenFull = { dismiss(); onOpenFull() })
    }

fun legacyPhotoEditor(context: Context, vm: MainViewModel, uri: Uri, onEdited: (Uri) -> Unit) =
    LegacyDialog(context, vm) { dismiss -> PhotoEditorDialog(uri = uri, onDismiss = dismiss, onEdited = { dismiss(); onEdited(it) }) }

fun legacyChatNotifications(
    context: Context, vm: MainViewModel, chat: ru.spiritus.android.data.ChatResponse,
    apply: (muted: Boolean?, until: String?, preview: Boolean?, sound: Boolean?, vibrate: Boolean?) -> Unit,
) = LegacyDialog(context, vm) { dismiss ->
    ChatNotificationDialog(
        chat = chat, onDismiss = dismiss,
        onMute = { muted, until -> apply(muted, if (muted) until else null, null, null, null) },
        onTogglePreview = { apply(null, null, it, null, null) },
        onToggleSound = { apply(null, null, null, it, null) },
        onToggleVibrate = { apply(null, null, null, null, it) },
    )
}
