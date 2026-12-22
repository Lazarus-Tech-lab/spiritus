package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReplyPreview
import ru.spiritus.android.legacy.components.avatarColorFor
import kotlin.math.roundToInt

/*
 * Ответ на сообщение (#8): свайп влево по сообщению, цитата в пузыре и панель «Ответ» над полем ввода.
 */

/** Цитата из сообщения, на которое отвечают, — так же, как её покажет сервер в [ReplyPreview]. */
internal fun MessageResponse.toReplyPreview(senderName: String?): ReplyPreview = ReplyPreview(
    id = id,
    senderId = senderId,
    senderDisplayName = senderName,
    body = body,
    kind = attachments.firstOrNull()?.kind,
    deleted = deleted
)

/** Подпись цитаты: текст, а без текста — вид вложения («Фото», «Голосовое сообщение» …). */
@Composable
internal fun replySnippet(reply: ReplyPreview): String {
    if (reply.deleted) return stringResource(R.string.reply_deleted)
    val text = TextStyles.strip(reply.body?.lineSequence()?.firstOrNull()?.trim().orEmpty())
    if (text.isNotEmpty()) return text
    return stringResource(
        when (reply.kind) {
            "IMAGE" -> R.string.reply_kind_photo
            "VIDEO" -> R.string.reply_kind_video
            "VOICE" -> R.string.reply_kind_voice
            "VIDEO_MESSAGE" -> R.string.reply_kind_video_note
            "AUDIO" -> R.string.reply_kind_audio
            "STICKER" -> R.string.reply_kind_sticker
            "DOCUMENT" -> R.string.reply_kind_file
            else -> R.string.reply_kind_message
        }
    )
}

@Composable
private fun replyAuthor(reply: ReplyPreview, chat: ChatResponse?, selfId: String?): String =
    if (reply.senderId == selfId) stringResource(R.string.reply_you)
    else reply.senderDisplayName
        ?: chat?.participants?.firstOrNull { it.userId == reply.senderId }?.displayName
        ?: ""

/** Цитата внутри пузыря: цветная полоска, автор, первая строка. Тап — прокрутить к исходному сообщению. */
@Composable
internal fun ReplyQuote(
    reply: ReplyPreview,
    chat: ChatResponse?,
    selfId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = avatarColorFor(reply.senderId)
    Row(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(end = 8.dp)
            .widthIn(min = 80.dp)
    ) {
        Box(Modifier.width(3.dp).height(38.dp).background(accent))
        Column(Modifier.padding(start = 6.dp, top = 2.dp, bottom = 2.dp)) {
            Text(
                replyAuthor(reply, chat, selfId),
                style = MaterialTheme.typography.labelMedium,
                color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                replySnippet(reply),
                style = MaterialTheme.typography.bodySmall.let {
                    if (reply.deleted) it.copy(fontStyle = FontStyle.Italic) else it
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Панель над полем ввода: «Ответ Имени: …» и крестик. */
@Composable
internal fun ReplyComposerBar(
    target: MessageResponse,
    chat: ChatResponse?,
    selfId: String?,
    onClick: () -> Unit,
    onCancel: () -> Unit
) {
    val senderName = chat?.participants?.firstOrNull { it.userId == target.senderId }?.displayName
    val reply = remember(target, senderName) { target.toReplyPreview(senderName) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Reply, contentDescription = null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.reply_to_name, replyAuthor(reply, chat, selfId)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    replySnippet(reply), style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.reply_cancel))
            }
        }
    }
}

/**
 * Свайп влево по сообщению — ответить (как в Telegram). Сообщение едет за пальцем, справа проявляется
 * стрелка; дальше порога — вибрация, отпустили — [onReply]. Вертикальная прокрутка ленты не мешает:
 * жест ловит только горизонтальное движение.
 */
@Composable
internal fun SwipeToReply(
    enabled: Boolean,
    onReply: () -> Unit,
    content: @Composable () -> Unit
) {
    if (!enabled) {
        content()
        return
    }
    val density = LocalDensity.current
    val thresholdPx = with(density) { 64.dp.toPx() }
    val maxPx = with(density) { 96.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.fillMaxWidth().pointerInput(Unit) {
            var crossed = false
            detectHorizontalDragGestures(
                onDragStart = { crossed = false },
                onDragEnd = {
                    if (crossed) onReply()
                    scope.launch { offset.animateTo(0f) }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f) } },
                onHorizontalDrag = { change, dx ->
                    val next = (offset.value + dx).coerceIn(-maxPx, 0f)
                    if (next != offset.value) change.consume()
                    if (!crossed && next <= -thresholdPx) {
                        crossed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    } else if (crossed && next > -thresholdPx) {
                        crossed = false
                    }
                    scope.launch { offset.snapTo(next) }
                }
            )
        }
    ) {
        val progress = (-offset.value / thresholdPx).coerceIn(0f, 1f)
        if (progress > 0f) {
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(32.dp)
                    .alpha(progress).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Reply, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)
                )
            }
        }
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) {
            content()
        }
    }
}
