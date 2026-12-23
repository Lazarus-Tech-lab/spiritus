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
        att.kind == "VOICE" || att.isAudio -> (att.durationSec?.let { formatDuration(it) }?.takeIf { it.isNotBlank() }?.let { context.getString(R.string.chat_preview_voice, it) } ?: context.getString(R.string.chat_preview_voice_plain))
        att.isImage -> context.getString(R.string.chat_preview_photo)
        att.isVideo -> context.getString(R.string.chat_preview_video)
        else -> context.getString(R.string.chat_preview_file, att.fileName)
    }
}

/** #258: текст черновика для строки ленты — без маркеров стилей, в одну строку. */
fun draftPreview(markdown: String): String =
    TextStyles.preview(markdown).replace(Regex("\\s+"), " ").trim()

/**
 * #263: иконка перед превью в ленте, если последнее сообщение — медиа без подписи. Вместо эмодзи
 * из строк (они остаются в уведомлениях) рисуем векторную иконку из набора приложения.
 */
fun chatPreviewIcon(chat: ChatResponse): Int? {
    val last = chat.lastMessage ?: return null
    if (chat.type == "SECRET" || last.deleted || !last.body.isNullOrBlank()) return null
    if (last.stickerId != null || last.attachments.any { it.isSticker }) return R.drawable.ic_sticker
    val att = last.attachments.firstOrNull() ?: return null
    return when {
        att.kind == "VIDEO_MESSAGE" -> R.drawable.ic_video_note
        att.kind == "VOICE" || att.isAudio -> R.drawable.ic_mic
        att.isImage -> R.drawable.ic_image
        att.isVideo -> R.drawable.ic_video
        else -> R.drawable.ic_file
    }
}

/** Убрать эмодзи-префикс строки превью («🎤 Голосовое…» → «Голосовое…»), если иконка рисуется отдельно. */
fun stripPreviewEmoji(text: String): String {
    val space = text.indexOf(' ')
    if (space <= 0 || space > 4) return text
    val head = text.substring(0, space)
    return if (head.none { it.isLetterOrDigit() }) text.substring(space + 1) else text
}

/** Текст второй строки в ленте чатов. */
fun chatPreview(context: Context, chat: ChatResponse, selfId: String?): String {
    val last = chat.lastMessage
    return when {
        chat.type == "SECRET" -> context.getString(R.string.secret_placeholder)
        last == null -> ""
        last.deleted -> context.getString(R.string.chat_deleted_message)
        // #318: присланный фон — не служебный текст, а «🎨 Фон чата».
        ru.spiritus.android.core.ChatBackgroundSpec.parseShare(last.body) != null -> context.getString(R.string.bg_shared_preview)
        // #327: опрос и список — значок перед вопросом.
        last.poll != null -> {
            val prefix = if (chat.type != "DIRECT" && chat.type != "SELF" && last.senderId == selfId) context.getString(R.string.chat_you) + ": " else ""
            prefix + (if (last.poll.kind == "CHECKLIST") "☑️ " else "📊 ") + last.poll.question
        }
        !last.body.isNullOrBlank() -> {
            val prefix = if (chat.type != "DIRECT" && chat.type != "SELF" && last.senderId == selfId) context.getString(R.string.chat_you) + ": " else ""
            prefix + ru.spiritus.android.ui.CustomEmoji.fallback(TextStyles.preview(last.body))
        }
        last.stickerId != null || last.attachments.any { it.isSticker } -> context.getString(R.string.stickers_title)
        last.attachments.isNotEmpty() -> mediaPreview(context, last)
        else -> context.getString(R.string.chat_attachment)
    }
}

fun chatTitle(context: Context, chat: ChatResponse, selfId: String?): String =
    if (chat.type == "SELF") context.getString(R.string.chat_saved_messages) else chat.displayTitle(selfId).ifBlank { chat.title ?: "…" }
