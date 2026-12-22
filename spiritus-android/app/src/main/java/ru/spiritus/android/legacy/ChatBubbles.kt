@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Пузыри сообщений и вложений в ленте чата: текст, фото, голосовые, кружки, стикеры.
// Вынесено из ChatScreens.kt (задача #3), поведение не менялось.

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.downloads.FileDownloads
import ru.spiritus.android.legacy.components.AttachmentAspectStore
import ru.spiritus.android.legacy.components.AttachmentCache
import ru.spiritus.android.legacy.components.BitmapCache
import ru.spiritus.android.legacy.components.RemoteImage
import ru.spiritus.android.legacy.components.avatarColorFor
import ru.spiritus.android.legacy.components.formatDuration
import ru.spiritus.android.legacy.components.formatFileSize
import ru.spiritus.android.legacy.components.formatTimeOfDay
import ru.spiritus.android.legacy.components.rememberLocale
import java.io.File

@Composable
internal fun MessageBubble(
    vm: MainViewModel,
    message: MessageResponse,
    chat: ChatResponse?,
    selfId: String?,
    secretKey: ByteArray? = null,
    highlighted: Boolean = false,
    /** Мультивыбор (#10): сообщение выбрано — подсветка всей строки как у подсвеченного (#43). */
    selected: Boolean = false,
    /** Тап по пузырю (в режиме выбора — переключить выбор). */
    onClick: () -> Unit = {},
    /** #155: текст пузыря можно выделять (SelectionContainer) — включается повторным долгим нажатием. */
    textSelectable: Boolean = false,
    autoPlayVoiceId: String? = null,
    onVoiceFinished: (String) -> Unit = {},
    onVoiceUserPlay: (String) -> Unit = {},
    onAutoPlayConsumed: () -> Unit = {},
    onOpenStickerPack: (String) -> Unit = {},
    onLongClick: () -> Unit,
    onImageClick: (AttachmentResponse) -> Unit,
    onComments: () -> Unit,
    onReplyClick: (String) -> Unit = {},
    /** Реакция (#9): выбран эмодзи (чип или двойной тап); что делать — решает экран. */
    onReact: ((String) -> Unit)? = null,
    /** Долгое нажатие на чип реакции (#59): показать, кто поставил. */
    onShowReactionUsers: ((String) -> Unit)? = null,
    /** Упоминание (#27): тап по @ник открывает профиль участника. */
    onOpenUser: (String) -> Unit = {},
    /** #157: тап по #тегу (только Избранное и каналы); null — теги не подсвечиваются. */
    onHashtag: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val locale = rememberLocale()
    val isOwn = message.senderId == selfId
    val senderParticipant = chat?.participants?.firstOrNull { it.userId == message.senderId }
    // #27: упоминания отображаются только в групповых чатах и каналах; в 1-на-1 «@ник» — обычный текст.
    val mentionParticipants = if (chat?.type == "GROUP" || chat?.type == "CHANNEL") chat.participants else emptyList()
    val showName = chat != null && chat.type != "DIRECT" && chat.type != "SELF" && !isOwn && !message.deleted
    val bubbleColor = if (isOwn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val stickerOnly = !message.deleted && message.body.isNullOrBlank() &&
        (message.stickerId != null || message.attachments.any { it.isSticker })
    val videoNoteOnly = !message.deleted && message.body.isNullOrBlank() &&
        message.attachments.any { it.kind == "VIDEO_MESSAGE" }
    val maxBubbleWidth = (LocalConfiguration.current.screenWidthDp * 0.8f).dp

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            // #43: зона нажатия и подсветка — вся строка чата, а не только пузырь.
            // Внутренние кнопки (play, стикер, чипы) имеют приоритет над этим модификатором.
            Modifier.fillMaxWidth()
                .background(
                    if (highlighted || selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    else Color.Transparent
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onDoubleClick = if (onReact != null && !message.deleted) ({ onReact(QUICK_REACTIONS.first()) }) else null
                ),
            contentAlignment = if (isOwn) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Column(
                Modifier.widthIn(max = maxBubbleWidth),
                horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start
            ) {
                if (stickerOnly || videoNoteOnly) {
                    // Stickers render bare: no bubble surface/padding at all (spec 10.8) —
                    // only the sticker, then time/read state below.
                    Column {
                        message.replyTo?.takeIf { !message.deleted }?.let { reply ->
                            ReplyQuote(reply, chat, selfId, onClick = { onReplyClick(reply.id) }, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        if (!message.forwardedFromNickname.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.Forward, contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    " " + stringResource(R.string.chat_forwarded_from, message.forwardedFromNickname),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        val stickerAtt = message.attachments.firstOrNull { it.isSticker }
                        val videoAtt = message.attachments.firstOrNull { it.kind == "VIDEO_MESSAGE" }
                        if (videoAtt != null && stickerAtt == null) {
                            VideoBubble(vm = vm, att = videoAtt, secretKey = secretKey, onLongClick = onLongClick)
                        } else if (stickerAtt != null) {
                            StickerBubble(
                                vm = vm, att = stickerAtt,
                                onClick = { stickerAtt.stickerPackId?.let(onOpenStickerPack) },
                                onLongClick = onLongClick
                            )
                        } else if (message.stickerId != null) {
                            StickerPlaceholder()
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(
                            topStart = 16.dp, topEnd = 16.dp,
                            bottomStart = if (isOwn) 16.dp else 4.dp,
                            bottomEnd = if (isOwn) 4.dp else 16.dp
                        ),
                        color = bubbleColor
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            if (!message.forwardedFromNickname.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Forward, contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        " " + stringResource(R.string.chat_forwarded_from, message.forwardedFromNickname),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (showName && senderParticipant != null) {
                                Text(
                                    senderParticipant.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = avatarColorFor(senderParticipant.userId),
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }
                            message.replyTo?.takeIf { !message.deleted }?.let { reply ->
                                ReplyQuote(reply, chat, selfId, onClick = { onReplyClick(reply.id) }, modifier = Modifier.padding(bottom = 4.dp))
                            }
                            if (message.deleted) {
                                Text(
                                    stringResource(R.string.chat_deleted_message),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (message.isUnsupported) {
                                Text(
                                    stringResource(R.string.chat_unsupported_message),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (message.stickerId != null || message.attachments.any { it.isSticker }) {
                                val stickerAtt = message.attachments.firstOrNull { it.isSticker }
                                if (stickerAtt != null) {
                                    StickerBubble(
                                        vm = vm, att = stickerAtt,
                                        onClick = { stickerAtt.stickerPackId?.let(onOpenStickerPack) }
                                    )
                                } else {
                                    StickerPlaceholder()
                                }
                                if (!message.body.isNullOrBlank()) {
                                    SelectableBody(textSelectable) {
                                        MessageBodyText(message.body, mentionParticipants, onOpenUser, onHashtag = onHashtag)
                                    }
                                }
                            } else {
                                // #163: 2+ фото — сеткой, остальные вложения следом.
                                val gridImages = message.attachments.filter { it.isImage && !it.isSticker }
                                val useGrid = gridImages.size >= 2
                                if (useGrid) {
                                    ImageGrid(gridImages, secretKey, onImageClick)
                                    Spacer(Modifier.height(6.dp))
                                }
                                for (att in message.attachments) {
                                    if (useGrid && att in gridImages) continue
                                    AttachmentView(
                                        vm = vm, att = att, secretKey = secretKey,
                                        onLongClick = onLongClick,
                                        autoPlay = autoPlayVoiceId == att.id,
                                        onVoiceFinished = onVoiceFinished,
                                        onVoiceUserPlay = onVoiceUserPlay,
                                        onAutoPlayConsumed = onAutoPlayConsumed,
                                        onImageClick = onImageClick
                                    )
                                }
                                if (!message.body.isNullOrBlank()) {
                                    SelectableBody(textSelectable) {
                                        MessageBodyText(message.body, mentionParticipants, onOpenUser, onHashtag = onHashtag)
                                    }
                                }
                            }
                        }
                    }
                }
                if (!message.deleted && message.reactions.isNotEmpty()) {
                    ReactionChips(
                        message.reactions,
                        alignEnd = isOwn,
                        onToggle = { onReact?.invoke(it) },
                        onShowUsers = onShowReactionUsers
                    )
                }
                // time + edited marker + read ticks live UNDER the bubble
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (message.editedAt != null && !message.deleted) {
                        Text(
                            stringResource(R.string.chat_edited) + " ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        formatTimeOfDay(message.createdAt, locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isOwn && !message.deleted && chat?.type != "SELF") {
                        val readAll = message.isReadByAll
                        val anyRead = message.readCount > 0
                        Icon(
                            if (anyRead) Icons.Filled.DoneAll else Icons.Filled.Done,
                            contentDescription = null,
                            modifier = Modifier.padding(start = 3.dp).size(16.dp),
                            tint = if (readAll) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (message.nonce != null && chat?.type == "SECRET") {
                        Icon(
                            Icons.Filled.Lock, contentDescription = null,
                            modifier = Modifier.padding(start = 3.dp).size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (chat?.type == "CHANNEL" && message.parentMessageId == null && !message.deleted) {
            // #83: есть непрочитанные комментарии — показываем их число акцентным цветом, иначе прежнее поведение.
            val unreadComments = message.unreadCommentCount
            TextButton(onClick = onComments) {
                Icon(Icons.Filled.Comment, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    " " + when {
                        unreadComments > 0 -> unreadComments.toString()
                        message.commentCount > 0 -> message.commentCount.toString()
                        else -> stringResource(R.string.chat_comments)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unreadComments > 0) MaterialTheme.colorScheme.primary else Color.Unspecified
                )
            }
        }
    }
}

@Composable
fun AttachmentView(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    onLongClick: () -> Unit = {},
    autoPlay: Boolean = false,
    onVoiceFinished: (String) -> Unit = {},
    onVoiceUserPlay: (String) -> Unit = {},
    onAutoPlayConsumed: () -> Unit = {},
    onImageClick: (AttachmentResponse) -> Unit
) {
    Box {
        AttachmentViewInner(
            vm = vm, att = att, secretKey = secretKey, onLongClick = onLongClick,
            autoPlay = autoPlay, onVoiceFinished = onVoiceFinished,
            onVoiceUserPlay = onVoiceUserPlay, onAutoPlayConsumed = onAutoPlayConsumed,
            onImageClick = onImageClick
        )
        // #42: у медиа ⋮ нет — действия в меню сообщения по долгому нажатию.
        if (!(att.isImage || att.isVideo || att.isAudio || att.isSticker)) {
            AttachmentActionsMenu(
                vm = vm, att = att, secretKey = secretKey,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
            )
        }
    }
}

@Composable
internal fun AttachmentViewInner(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    onLongClick: () -> Unit = {},
    autoPlay: Boolean = false,
    onVoiceFinished: (String) -> Unit = {},
    onVoiceUserPlay: (String) -> Unit = {},
    onAutoPlayConsumed: () -> Unit = {},
    onOpenStickerPack: (String) -> Unit = {},
    onImageClick: (AttachmentResponse) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when {
        att.isImage -> {
            Box(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp))
                    .clickable { onImageClick(att) }
            ) {
                RemoteImage(
                    path = "/api/attachments/${att.id}/content?variant=thumb",
                    modifier = Modifier,
                    authenticated = true,
                    transformBytes = secretKey?.let { key -> { data -> SecretCrypto.decryptFile(key, data) } },
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    fitWidth = true
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        att.isAudio -> {
            VoiceBubble(
                vm = vm, att = att, secretKey = secretKey, autoPlay = autoPlay,
                onFinished = onVoiceFinished, onUserPlay = onVoiceUserPlay,
                onAutoPlayConsumed = onAutoPlayConsumed
            )
            Spacer(Modifier.height(6.dp))
        }
        att.isVideo -> {
            VideoBubble(vm = vm, att = att, secretKey = secretKey, onLongClick = onLongClick)
            Spacer(Modifier.height(6.dp))
        }
        else -> {
            val icon = if (att.isVideo) Icons.Filled.Movie else Icons.Filled.InsertDriveFile
            val downloads by FileDownloads.state.collectAsState()
            val dl = downloads[att.id]
            // #24: файлы и документы грузятся сами, если это разрешено для текущей сети
            // и размер файла не превышает лимит; иначе — по тапу, как раньше.
            val autoConfig by vm.settings.autoDownload.collectAsState(initial = AutoDownloadConfig.DEFAULT)
            val isWifi = rememberIsWifi()
            val autoAllowed = autoConfig.allows(MediaKind.FILE, att.sizeBytes, isWifi)
            LaunchedEffect(att.id, autoAllowed) {
                if (!autoAllowed) return@LaunchedEffect
                if (FileDownloads.state.value.containsKey(att.id)) return@LaunchedEffect
                if (withContext(Dispatchers.IO) { isAttachmentCached(context, att.id) }) return@LaunchedEffect
                FileDownloads.start(
                    key = att.id,
                    block = { report ->
                        downloadPossiblyDecrypted(context, vm, att.id, att.fileName, secretKey, report)
                    },
                    onDone = { },
                    cleanup = { AttachmentCache.file(context, "att_${att.id}.enc.part").delete() }
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.clickable(enabled = dl == null || dl.paused) {
                    if (dl == null) {
                        FileDownloads.start(
                            key = att.id,
                            block = { report ->
                                downloadPossiblyDecrypted(context, vm, att.id, att.fileName, secretKey, report)
                            },
                            onDone = { file -> if (file != null) openFile(context, file, att.contentType) },
                            cleanup = { AttachmentCache.file(context, "att_${att.id}.enc.part").delete() }
                        )
                    } else {
                        FileDownloads.resume(att.id)
                    }
                }
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(att.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (dl != null) {
                            // Скачивание: прогресс-бар с паузой и отменой прямо на сообщении.
                            val fraction = dl.fraction
                            if (fraction != null) {
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                            }
                            Row(
                                Modifier.padding(top = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    formatFileSize(dl.read) +
                                        (if (dl.total > 0) " / ${formatFileSize(dl.total)}" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        if (dl.paused) FileDownloads.resume(att.id)
                                        else FileDownloads.pause(att.id)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        if (dl.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                        contentDescription = stringResource(
                                            if (dl.paused) R.string.download_resume else R.string.download_pause
                                        ),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { FileDownloads.cancel(att.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.download_cancel),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else {
                            Text(
                                formatFileSize(att.sizeBytes) + (att.durationSec?.let { " · ${formatDuration(it)}" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** #24: прогресс ручной загрузки видео — на пузыре, с паузой и отменой (как у файла). */
@Composable
internal fun VideoDownloadProgress(
    dl: FileDownloads.DownloadState,
    onPauseResume: () -> Unit,
    onCancel: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val fraction = dl.fraction
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(0.7f))
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.7f))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatFileSize(dl.read) +
                    (if (dl.total > 0) " / ${formatFileSize(dl.total)}" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onPauseResume, modifier = Modifier.size(28.dp)) {
                Icon(
                    if (dl.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = stringResource(
                        if (dl.paused) R.string.download_resume else R.string.download_pause
                    ),
                    modifier = Modifier.size(16.dp),
                    tint = Color.White
                )
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.download_cancel),
                    modifier = Modifier.size(16.dp),
                    tint = Color.White
                )
            }
        }
    }
}

/** #24: видео не автозагружается (настройка/лимит/сбой) — кнопка «Скачать» с размером файла. */
@Composable
internal fun ManualVideoDownload(
    att: AttachmentResponse,
    hint: String?,
    onDownload: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .combinedClickable(onClick = onDownload, onLongClick = onLongClick)
            .padding(16.dp)
    ) {
        Icon(
            Icons.Filled.Download,
            contentDescription = stringResource(R.string.action_download),
            tint = Color.White,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.action_download), color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Text(
            formatFileSize(att.sizeBytes),
            color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.labelSmall
        )
        if (hint != null) {
            Text(hint, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun VoiceBubble(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    autoPlay: Boolean = false,
    onFinished: (String) -> Unit = {},
    onUserPlay: (String) -> Unit = {},
    onAutoPlayConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    var player by remember(att.id) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(att.id) { mutableStateOf(false) }
    var loading by remember(att.id) { mutableStateOf(false) }
    var positionMs by remember(att.id) { mutableIntStateOf(0) }
    var durationMs by remember(att.id) { mutableIntStateOf(0) }
    var played by remember(att.id) { mutableStateOf(VoicePlayedStore.isPlayed(context, att.id)) }
    var speed by remember(att.id) { mutableFloatStateOf(1f) }
    /** #136: свайп/тап по волне — перемотка; во время перетаскивания показываем scrubMs. */
    var scrubbing by remember(att.id) { mutableStateOf(false) }
    var scrubMs by remember(att.id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // #75: аудиофокус запрашивается только в момент реального воспроизведения.
    val audioFocus = remember(att.id) { MediaAudioFocus(context, AudioAttributes.CONTENT_TYPE_SPEECH) { runCatching { player?.pause() }; playing = false } }

    DisposableEffect(att.id) {
        onDispose {
            audioFocus.abandon()
            runCatching { player?.release() }
            player = null
        }
    }

    fun markPlayed() {
        if (!played) {
            VoicePlayedStore.mark(context, att.id)
            played = true
        }
    }

    fun startPlayback() {
        // #75: фокус запрашиваем ПЕРЕД реальным стартом — покрывает и resume, и ветку нового плеера.
        if (!audioFocus.request()) return
        val existing = player
        if (existing != null) {
            runCatching { existing.playbackParams = android.media.PlaybackParams().setSpeed(speed) }
            existing.start()
            playing = true
            markPlayed()
            onUserPlay(att.id)
            return
        }
        loading = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.audio", secretKey)
                }
                val p = withContext(Dispatchers.IO) {
                    MediaPlayer().apply {
                        setAudioAttributes(audioFocus.audioAttributes())
                        setDataSource(file.absolutePath)
                        prepare()
                    }
                }
                durationMs = p.duration
                p.setOnCompletionListener {
                    audioFocus.abandon()
                    playing = false
                    positionMs = 0
                    runCatching { it.seekTo(0) }
                    onFinished(att.id)
                }
                player = p
                runCatching { p.playbackParams = android.media.PlaybackParams().setSpeed(speed) }
                p.start()
                playing = true
                markPlayed()
                onUserPlay(att.id)
            } catch (e: Exception) {
                // playback failed; keep UI quiet
                audioFocus.abandon() // #75: скачивание/prepare не удалось — фокус освобождаем
            } finally {
                loading = false
            }
        }
    }

    fun pausePlayback() {
        runCatching { player?.pause() }
        audioFocus.abandon()
        playing = false
    }

    /** #136: перемотка тапом/свайпом по волне (как в Telegram). */
    fun seekTo(ms: Int) {
        val p = player ?: return
        if (durationMs <= 0) return
        val target = ms.coerceIn(0, durationMs)
        runCatching { p.seekTo(target) }
        positionMs = target
    }

    LaunchedEffect(autoPlay) {
        if (autoPlay && !playing && !loading) {
            // Автопереход к следующему голосовому — одноразовый: иначе при пролистывании
            // к сообщению позже оно снова схватит аудиофокус и поставит фоновый плеер на паузу.
            onAutoPlayConsumed()
            startPlayback()
        }
    }

    // #42: начало новой записи останавливает все плееры.
    LaunchedEffect(VoicePlayback.stopTick) {
        if (VoicePlayback.stopTick > 0) pausePlayback()
    }

    LaunchedEffect(playing) {
        if (playing) {
            while (playing) {
                delay(300)
                runCatching {
                    val p = player ?: return@runCatching
                    positionMs = p.currentPosition
                    if (!p.isPlaying) playing = false
                }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!played) {
            Box(
                Modifier.size(8.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(6.dp))
        }
        IconButton(onClick = { if (playing) pausePlayback() else startPlayback() }) {
            when {
                loading -> CircularProgressIndicator(Modifier.size(24.dp))
                playing -> Icon(Icons.Filled.Pause, contentDescription = null)
                else -> Icon(Icons.Filled.PlayArrow, contentDescription = null)
            }
        }
        Column {
            val levels = remember(att.id, att.waveform) {
                WaveformCodec.decode(att.waveform) ?: WaveformCodec.placeholder(att.id)
            }
            WaveformBars(
                levels = levels,
                progress = if (durationMs > 0) {
                    (if (scrubbing) scrubMs else positionMs).toFloat() / durationMs
                } else 0f,
                activeColor = MaterialTheme.colorScheme.primary,
                inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .width(150.dp).height(26.dp)
                    // #136: тап — перемотка в точку, свайп — живая перемотка, как в Telegram.
                    .pointerInput(att.id, durationMs) {
                        detectTapGestures { offset ->
                            if (durationMs > 0) seekTo((offset.x / size.width * durationMs).toInt())
                        }
                    }
                    .pointerInput(att.id, durationMs) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                if (durationMs > 0) {
                                    scrubbing = true
                                    scrubMs = (offset.x / size.width * durationMs).toInt()
                                        .coerceIn(0, durationMs)
                                }
                            },
                            onDrag = { change, _ ->
                                if (durationMs > 0) {
                                    change.consume()
                                    scrubMs = (change.position.x / size.width * durationMs).toInt()
                                        .coerceIn(0, durationMs)
                                }
                            },
                            onDragEnd = {
                                if (scrubbing) seekTo(scrubMs)
                                scrubbing = false
                            },
                            onDragCancel = { scrubbing = false }
                        )
                    }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDuration((if (durationMs > 0) durationMs / 1000 else att.durationSec ?: 0).takeIf { it > 0 }),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    " ×" + if (speed == 1f) "1" else if (speed == 1.5f) "1.5" else "2",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        speed = when (speed) {
                            1f -> 1.5f
                            1.5f -> 2f
                            else -> 1f
                        }
                        runCatching {
                            player?.playbackParams = android.media.PlaybackParams().setSpeed(speed)
                        }
                    }.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

/** #42: общий сигнал «остановить все голосовые плееры» — запись нового голосового гасит старые. */
internal object VoicePlayback {
    var stopTick by mutableIntStateOf(0)
        private set

    fun stopAll() { stopTick++ }
}

internal object VoicePlayedStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences("voice_played", Context.MODE_PRIVATE)

    fun isPlayed(context: Context, id: String): Boolean =
        prefs(context).getStringSet("ids", emptySet())?.contains(id) == true

    fun mark(context: Context, id: String) {
        val p = prefs(context)
        val set = (p.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet()
        if (set.add(id)) p.edit().putStringSet("ids", set).apply()
    }
}

@Composable
internal fun VideoBubble(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val isRound = att.kind == "VIDEO_MESSAGE"
    var filePath by remember(att.id) { mutableStateOf<String?>(null) }
    var playFailed by remember(att.id) { mutableStateOf(false) }
    var isPlayingUi by remember(att.id) { mutableStateOf(false) }
    // Кружок (#14): при запуске пользователем раскрывается и показывает перемотку.
    var expanded by remember(att.id) { mutableStateOf(false) }
    var positionMs by remember(att.id) { mutableLongStateOf(0L) }
    var durationMs by remember(att.id) { mutableLongStateOf(((att.durationSec ?: 0) * 1000).toLong()) }
    var scrubbing by remember(att.id) { mutableStateOf(false) }
    var playerRef by remember(att.id) { mutableStateOf<MediaPlayer?>(null) }
    var videoRatio by remember(att.id) {
        mutableStateOf(AttachmentAspectStore.get(context, att.id))
    }
    // #75: аудиофокус запрашивается только в момент реального воспроизведения.
    val audioFocus = remember(att.id) { MediaAudioFocus(context, AudioAttributes.CONTENT_TYPE_MOVIE) { runCatching { playerRef?.pause() }; isPlayingUi = false } }

    // #24: автозагрузка видео управляется настройками (Wi-Fi/мобильная сеть + лимит размера).
    // Выключена — не качаем сами, но уже лежащее в кэше показываем всегда; запуск по тапу.
    val autoConfig by vm.settings.autoDownload.collectAsState(initial = AutoDownloadConfig.DEFAULT)
    val isWifi = rememberIsWifi()
    val autoAllowed = autoConfig.allows(MediaKind.VIDEO, att.sizeBytes, isWifi)
    var loadFailed by remember(att.id) { mutableStateOf(false) }

    LaunchedEffect(att.id, autoAllowed) {
        val cached = withContext(Dispatchers.IO) { isAttachmentCached(context, att.id) }
        if (!autoAllowed && !cached) return@LaunchedEffect
        loadFailed = false
        val file = try {
            withContext(Dispatchers.IO) {
                downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.mp4", secretKey)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (file != null && file.exists() && file.length() > 0) filePath = file.absolutePath
        else loadFailed = true
    }

    // Poster: first frame extracted once and cached on disk (instant, no black flash).
    val posterBitmap by produceState<android.graphics.Bitmap?>(null, att.id, filePath) {
        val path = filePath ?: return@produceState
        val frameFile = AttachmentCache.file(context, "videoframe_$att.id.jpg")
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (frameFile.exists() && frameFile.length() > 0) {
                    android.graphics.BitmapFactory.decodeFile(frameFile.absolutePath)
                } else {
                    val retriever = android.media.MediaMetadataRetriever()
                    retriever.setDataSource(path)
                    val frame = retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    retriever.release()
                    if (frame != null) {
                        runCatching {
                            frameFile.outputStream().use { out ->
                                frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                            }
                        }
                    }
                    frame
                }
            }.getOrNull()
        }
    }

    DisposableEffect(att.id) {
        onDispose {
            audioFocus.abandon()
            runCatching { playerRef?.release() }
            playerRef = null
        }
    }

    var lastToggleAtMs by remember(att.id) { mutableStateOf(0L) }
    // Кружки не автозапускаются: тап — воспроизведение со звуком и раскрытие, тап ещё раз — пауза.
    fun togglePlay() {
        val now = System.currentTimeMillis()
        if (now - lastToggleAtMs < 350) return
        lastToggleAtMs = now
        val mp = playerRef
        if (mp == null) {
            isPlayingUi = !isPlayingUi
            return
        }
        if (mp.isPlaying) {
            mp.pause()
            audioFocus.abandon()
            isPlayingUi = false
        } else {
            // #75: звук включаем только если фокус granted.
            if (audioFocus.request()) {
                mp.setVolume(1f, 1f)
                mp.start()
                isPlayingUi = true
                if (isRound) expanded = true
            }
        }
    }

    // Перемотка раскрытого кружка: позиция обновляется, пока он раскрыт.
    LaunchedEffect(att.id, expanded) {
        while (expanded) {
            val mp = playerRef
            if (mp != null && !scrubbing) {
                runCatching {
                    positionMs = mp.currentPosition.toLong()
                    val d = mp.duration
                    if (d > 0) durationMs = d.toLong()
                }
            }
            delay(100)
        }
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val expandedSize = minOf(280.dp, (screenWidthDp * 0.78f).dp)
    val circleSize by animateDpAsState(
        targetValue = if (isRound && expanded) expandedSize else 190.dp,
        label = "video-note-size"
    )

    Column {
        Box(
            modifier = if (isRound) {
                Modifier.size(circleSize).clip(CircleShape)
            } else if (videoRatio != null) {
                Modifier.widthIn(max = (LocalConfiguration.current.screenWidthDp * 0.8f).dp)
                    .heightIn(max = 420.dp)
                    .aspectRatio(videoRatio!!)
                    .clip(RoundedCornerShape(12.dp))
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
            }.background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val path = filePath
            if (playFailed && path != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable {
                        openFile(context, File(path), att.contentType)
                    }
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Movie, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(
                                att.fileName.ifBlank { stringResource(R.string.chat_attachment) },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1
                            )
                            Text(
                                stringResource(R.string.video_play_error),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            } else if (path != null) {
                posterBitmap?.let { poster ->
                    Image(
                        bitmap = poster.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                }
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.view.TextureView(ctx).apply {
                            layoutParams = android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isOpaque = false
                            setOnClickListener { togglePlay() }
                            setOnLongClickListener { onLongClick(); true }
                            surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                                    val mp = MediaPlayer()
                                    mp.setAudioAttributes(audioFocus.audioAttributes())
                                    runCatching {
                                        mp.setDataSource(path)
                                        mp.setSurface(android.view.Surface(st))
                                        mp.prepareAsync()
                                    }.onFailure { playFailed = true }
                                    mp.setOnPreparedListener { media ->
                                        if (media.videoWidth > 0 && media.videoHeight > 0) {
                                            videoRatio = media.videoWidth.toFloat() / media.videoHeight.toFloat()
                                            AttachmentAspectStore.put(context, att.id, media.videoWidth, media.videoHeight)
                                            applyVideoTransform(this@apply, media.videoWidth, media.videoHeight, w, h, isRound)
                                        }
                                        playerRef = media
                                        runCatching { media.duration }.getOrNull()?.let { d ->
                                            if (d > 0) durationMs = d.toLong()
                                        }
                                        media.setOnCompletionListener {
                                            audioFocus.abandon()
                                            isPlayingUi = false
                                            runCatching { it.seekTo(0) }
                                            positionMs = 0L
                                            if (isRound) expanded = false
                                        }
                                        media.setOnErrorListener { _, _, _ -> playFailed = true; true }
                                        if (isPlayingUi) {
                                            media.setVolume(1f, 1f)
                                            media.start()
                                        } else {
                                            // #14: кружки не должны проигрываться сами при входе в чат —
                                            // статичный первый кадр рисует постер под TextureView,
                                            // MediaPlayer не запускаем до тапа пользователя.
                                            media.setVolume(0f, 0f)
                                        }
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                                    playerRef?.let { media ->
                                        if (media.videoWidth > 0) {
                                            applyVideoTransform(this@apply, media.videoWidth, media.videoHeight, w, h, isRound)
                                        }
                                    }
                                }

                                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                                    audioFocus.abandon()
                                    runCatching { playerRef?.release() }
                                    playerRef = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (!isPlayingUi) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.combinedClickable(onClick = { togglePlay() }, onLongClick = onLongClick)
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow, contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                // #24: пока файла нет — либо идёт ручная загрузка (прогресс на пузыре),
                // либо автозагрузка выключена/не удалась: показываем кнопку «Скачать».
                val downloads by FileDownloads.state.collectAsState()
                val dl = downloads[att.id]
                when {
                    dl != null -> VideoDownloadProgress(
                        dl = dl,
                        onPauseResume = {
                            if (dl.paused) FileDownloads.resume(att.id) else FileDownloads.pause(att.id)
                        },
                        onCancel = { FileDownloads.cancel(att.id) }
                    )
                    !autoAllowed || loadFailed -> ManualVideoDownload(
                        att = att,
                        hint = if (!autoAllowed) stringResource(R.string.autodl_off_hint) else null,
                        onDownload = {
                            FileDownloads.start(
                                key = att.id,
                                block = { report ->
                                    downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.mp4", secretKey, report)
                                },
                                onDone = { file ->
                                    if (file != null && file.exists() && file.length() > 0) {
                                        filePath = file.absolutePath
                                        loadFailed = false
                                    } else loadFailed = true
                                },
                                cleanup = { AttachmentCache.file(context, "att_${att.id}.enc.part").delete() }
                            )
                        },
                        onLongClick = onLongClick
                    )
                    else -> CircularProgressIndicator(color = Color.White)
                }
            }
            if (isRound && expanded) {
                // Перемотка по кругу (как обод записи), белая. Жест ловим только у края кольца,
                // чтобы тап по центру по-прежнему ставил паузу/играл.
                val totalMs = durationMs.coerceAtLeast(1L)
                val progress = (positionMs.coerceIn(0L, totalMs).toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .matchParentSize()
                        .padding(2.dp)
                        .pointerInput(totalMs) {
                            fun posToMs(pos: androidx.compose.ui.geometry.Offset): Long {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val angle = Math.toDegrees(
                                    kotlin.math.atan2((pos.y - cy).toDouble(), (pos.x - cx).toDouble())
                                ).toFloat()
                                val fromTop = (angle + 90f + 360f) % 360f // 0° сверху, по часовой
                                return ((fromTop / 360f) * totalMs).toLong().coerceIn(0L, totalMs)
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val dx = down.position.x - cx
                                val dy = down.position.y - cy
                                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                                val outer = minOf(size.width, size.height) / 2f
                                val inner = outer - 28.dp.toPx()
                                if (dist < inner || dist > outer) {
                                    // Тап по центру — пауза/продолжение. Раньше его ловил только
                                    // TextureView под ободом: как только кружок раскрывался,
                                    // остановить воспроизведение было нельзя. Удержание и свайп
                                    // не перехватываем — меню сообщения и прокрутку ленты
                                    // обрабатывают TextureView и сама лента.
                                    val slop = 18.dp.toPx()
                                    var aborted = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: continue
                                        if (!change.pressed) {
                                            val heldMs = change.uptimeMillis - down.uptimeMillis
                                            if (!aborted && heldMs < 400) togglePlay()
                                            break
                                        }
                                        val ddx = change.position.x - down.position.x
                                        val ddy = change.position.y - down.position.y
                                        if (ddx * ddx + ddy * ddy > slop * slop) aborted = true
                                        if (change.isConsumed) aborted = true
                                    }
                                    return@awaitEachGesture
                                }
                                down.consume()
                                scrubbing = true
                                val startMs = posToMs(down.position)
                                positionMs = startMs
                                runCatching { playerRef?.seekTo(startMs.toInt()) }
                                do {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { c ->
                                        if (c.pressed) {
                                            c.consume()
                                            val ms = posToMs(c.position)
                                            positionMs = ms
                                            runCatching { playerRef?.seekTo(ms.toInt()) }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                scrubbing = false
                            }
                        }
                ) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        // На паузе обод и точка прогресса чуть толще: видно, что плеер стоит.
                        val paused = !isPlayingUi
                        val strokeWidth = if (paused) 6.dp.toPx() else 4.dp.toPx()
                        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = strokeWidth,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                        val diameter = minOf(size.width, size.height) - strokeWidth
                        val ringRadius = diameter / 2f
                        val ringCenter = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                        val topLeft = androidx.compose.ui.geometry.Offset(
                            ringCenter.x - ringRadius,
                            ringCenter.y - ringRadius
                        )
                        val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)
                        drawArc(
                            color = Color.White.copy(alpha = 0.28f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                        drawArc(
                            color = Color.White,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke
                        )
                        // Точка текущего прогресса на ободе (на паузе — крупнее).
                        val dotAngle = Math.toRadians((-90f + 360f * progress).toDouble())
                        drawCircle(
                            color = Color.White,
                            radius = if (paused) 7.dp.toPx() else 5.dp.toPx(),
                            center = androidx.compose.ui.geometry.Offset(
                                ringCenter.x + ringRadius * kotlin.math.cos(dotAngle).toFloat(),
                                ringCenter.y + ringRadius * kotlin.math.sin(dotAngle).toFloat()
                            )
                        )
                    }
                }
            }
        }
        val durationLabel = if (isRound && expanded) {
            "${formatDuration((positionMs / 1000).toInt())} / ${formatDuration((durationMs / 1000).toInt())}"
        } else {
            att.durationSec?.let { formatDuration(it) }
        }
        if (durationLabel != null) {
            Text(
                durationLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

internal fun applyVideoTransform(view: android.view.TextureView, videoW: Int, videoH: Int, viewW: Int, viewH: Int, centerCrop: Boolean) {
    if (videoW <= 0 || videoH <= 0 || viewW <= 0 || viewH <= 0) return
    // TextureView already stretches the buffer to the view bounds; the
    // transform must supply only the RELATIVE factor vs that default stretch.
    val stretchX = viewW.toFloat() / videoW
    val stretchY = viewH.toFloat() / videoH
    val uniform = if (centerCrop) maxOf(stretchX, stretchY) else minOf(stretchX, stretchY)
    val fx = uniform / stretchX
    val fy = uniform / stretchY
    val matrix = android.graphics.Matrix().apply {
        setScale(fx, fy, viewW / 2f, viewH / 2f)
    }
    view.setTransform(matrix)
}

/**
 * Ключ кэша стикера в чате (#100): предпочитаем stickerId — у снапшота-вложения ([AttachmentResponse.id])
 * он новый при каждой отправке, а стикер один и тот же. Без stickerId (старый сервер) — id вложения.
 * Расширения нет намеренно: один файл (WebP или старый WebM) скачивается один раз во всех местах,
 * а формат определяется по сигнатуре — см. [stickerFileIsImage].
 */
internal fun stickerCacheKey(att: AttachmentResponse): String =
    "sticker_${att.stickerId ?: att.id}"

@Composable
internal fun StickerBubble(
    vm: MainViewModel,
    att: AttachmentResponse,
    onClick: () -> Unit = {},
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    var filePath by remember(att.id) { mutableStateOf<String?>(null) }
    var failed by remember(att.id) { mutableStateOf(false) }
    // #171: загрузка не удалась — понятный индикатор с повтором вместо вечного скелетона.
    var loadFailed by remember(att.id) { mutableStateOf(false) }
    var attempt by remember(att.id) { mutableIntStateOf(0) }

    LaunchedEffect(att.id, attempt) {
        loadFailed = false
        val file = runCatching {
            withContext(Dispatchers.IO) {
                // #100: ключуем по stickerId — снапшот-вложение (att.id) новый при каждой
                // отправке, а сам стикер один и тот же; содержимое качаем по id вложения.
                AttachmentCache.obtain(context, stickerCacheKey(att)) { dest ->
                    vm.api.downloadAttachmentTo(att.id, dest)
                }
            }
        }.getOrNull()
        if (file != null && file.exists() && file.length() > 0) filePath = file.absolutePath else loadFailed = true
    }

    val path = filePath
    val file = path?.let { File(it) }
    // Новый стикер — WebP-картинка с альфой, старый — WebM: формат файла, а не contentType.
    val isImage = remember(path) { file != null && stickerFileIsImage(file) }
    // GIF/анимированный WebP — играем анимацию (#этап GIF-стикеров).
    val animated = remember(path) { file != null && stickerFileIsAnimated(file) }
    val bitmap = if (isImage && file != null) {
        remember(path) {
            val key = "sticker:$path"
            BitmapCache.get(key) ?: decodeStickerBitmap(file)?.also { BitmapCache.put(key, it) }
        }
    } else {
        null
    }

    Box(
        Modifier.size(170.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = { if (loadFailed && path == null) attempt++ else onClick() },
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            loadFailed && path == null -> StickerLoadError(Modifier.fillMaxSize())
            // Анимированный стикер: цикл играет сам; если не вышло (API < 28, ошибка
            // декодирования) — статичный кадр, а при его отсутствии скелетон.
            animated && path != null -> AnimatedSticker(path, Modifier.fillMaxSize()) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    StickerSkeleton(Modifier.fillMaxSize())
                }
            }
            bitmap != null -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
            // Старый WebM-стикер — только если файл уже скачан и это не картинка.
            // Играет без звука и без аудиофокуса (TextureView + MediaPlayer): VideoView
            // при прогрузке стикера в чат ставил фоновую музыку на паузу.
            path != null && !isImage && !failed -> androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.view.TextureView(ctx).apply {
                        isOpaque = false
                        var mp: MediaPlayer? = null
                        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                st: android.graphics.SurfaceTexture, w: Int, h: Int
                            ) {
                                val player = MediaPlayer()
                                mp = player
                                runCatching {
                                    player.setDataSource(path)
                                    player.setSurface(android.view.Surface(st))
                                    player.prepareAsync()
                                }.onFailure { failed = true }
                                player.setOnPreparedListener {
                                    it.setVolume(0f, 0f)
                                    it.isLooping = true
                                    it.start()
                                }
                                player.setOnErrorListener { _, _, _ -> failed = true; true }
                            }

                            override fun onSurfaceTextureSizeChanged(
                                st: android.graphics.SurfaceTexture, w: Int, h: Int
                            ) {}

                            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                                runCatching { mp?.release() }
                                mp = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            // Загрузка, ошибка или нечитаемый файл — один и тот же скелетон фиксированного
            // размера: раньше здесь было имя файла (атрибут не должен попадать в ленту),
            // а размер пузыря менялся — чат прыгал.
            else -> StickerSkeleton(Modifier.fillMaxSize())
        }
    }
}

/** #171: стикер не загрузился — значок и подсказка «нажмите, чтобы повторить», без имени файла. */
@Composable
private fun StickerLoadError(modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.BrokenImage, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.sticker_load_failed),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

/** #171: сообщение-стикер без вложения (ещё не пришло/снапшот) — та же плашка загрузки. */
@Composable
internal fun StickerPlaceholder() = StickerSkeleton(Modifier.size(170.dp))

/**
 * Скелетон стикера: серая плашка с мягкой пульсацией. Занимает всё место бабла, поэтому
 * лента не меняет высоту при загрузке/ошибке.
 */
@Composable
private fun StickerSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "stickerSkeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(900)),
        label = "stickerSkeletonAlpha"
    )
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha))
    )
}

/** #155: оборачивает текст в SelectionContainer только когда включено выделение. */
@Composable
private fun SelectableBody(enabled: Boolean, content: @Composable () -> Unit) {
    if (enabled) androidx.compose.foundation.text.selection.SelectionContainer { content() } else content()
}
