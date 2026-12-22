package ru.spiritus.android.ui.chats

import android.content.Context
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.formatDuration

/** #42: превью последнего сообщения по типу медиа, а не имя файла вложения. */
fun mediaPreview(context: Context, last: MessageResponse): String {
    val att = last.attachments.firstOrNull() ?: return context.getString(R.string.chat_attachment)
    return when {
        last.attachments.any { it.isSticker } -> context.getString(R.string.chat_preview_sticker)
        att.kind == "VIDEO_MESSAGE" -> context.getString(R.string.chat_preview_video_note)
        att.kind == "VOICE" || att.isAudio -> context.getString(R.string.chat_preview_voice, formatDuration(att.durationSec))
        att.isImage -> context.getString(R.string.chat_preview_photo)
        att.isVideo -> context.getString(R.string.chat_preview_video)
        else -> context.getString(R.string.chat_preview_file, att.fileName)
    }
}

/** Текст второй строки в ленте чатов. */
/** #258: текст черновика для строки ленты — без маркеров стилей, в одну строку. */
fun draftPreview(markdown: String): String =
    ru.spiritus.android.core.TextStyles.strip(markdown).replace(Regex("\\s+"), " ").trim()

fun chatPreview(context: Context, chat: ChatResponse, selfId: String?): String {
    val last = chat.lastMessage
    return when {
        chat.type == "SECRET" -> context.getString(R.string.secret_placeholder)
        last == null -> ""
        last.deleted -> context.getString(R.string.chat_deleted_message)
        !last.body.isNullOrBlank() -> {
            val prefix = if (chat.type != "DIRECT" && chat.type != "SELF" && last.senderId == selfId) context.getString(R.string.chat_you) + ": " else ""
            prefix + TextStyles.strip(last.body)
        }
        last.stickerId != null || last.attachments.any { it.isSticker } -> context.getString(R.string.stickers_title)
        last.attachments.isNotEmpty() -> mediaPreview(context, last)
        else -> context.getString(R.string.chat_attachment)
    }
}

fun chatTitle(context: Context, chat: ChatResponse, selfId: String?): String =
    if (chat.type == "SELF") context.getString(R.string.chat_saved_messages) else chat.displayTitle(selfId).ifBlank { chat.title ?: "…" }
