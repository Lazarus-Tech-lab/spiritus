package ru.spiritus.android.ui.chat

import android.content.Context
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount
import ru.spiritus.android.data.ReplyPreview

/* Чистая логика ленты: слияние страниц, реакции, действия над сообщением. Покрыта тестами. */

/**
 * Вливает свежую первую страницу истории в уже открытую (и возможно пролистанную) ленту (#100):
 * известные сообщения обновляются по id, новые добавляются в конец, а загруженные вверх
 * старые страницы не выбрасываются. Пустая лента просто принимает страницу целиком.
 */
internal fun mergeTimeline(existing: List<MessageResponse>, fresh: List<MessageResponse>): List<MessageResponse> {
    if (existing.isEmpty()) return fresh
    val byId = fresh.associateBy { it.id }
    val known = existing.map { it.id }.toSet()
    return existing.map { byId[it.id] ?: it } + fresh.filter { it.id !in known }
}

/** Быстрые реакции в меню сообщения; первая — та, что ставится двойным тапом. */
internal val QUICK_REACTIONS = listOf("👍", "❤️", "🔥", "🥰", "👏", "😁", "😂", "😮", "😢", "👎", "🎉", "🤩", "🤔", "🤯")

/** Недавние [recents] первыми, затем остальные из [base] без дублей. */
internal fun sortedQuickReactions(recents: List<String>, base: List<String> = QUICK_REACTIONS): List<String> {
    val rec = recents.filter { it in base }.distinct()
    return rec + base.filter { it !in recents }
}

/** Что сделать по выбору [emoji]: null — снять мою реакцию, иначе поставить. */
internal fun MessageResponse.reactionAfterPick(emoji: String): String? =
    if (myReaction == emoji) null else emoji

/**
 * Оптимистичное применение реакции к сообщению — чтобы чип отозвался сразу, до ответа сервера.
 * [emoji] null — снять мою реакцию.
 */
internal fun MessageResponse.withMyReaction(emoji: String?): MessageResponse {
    val old = myReaction
    if (old == emoji) return this
    var list = reactions
    if (old != null) {
        list = list.mapNotNull { r ->
            if (r.emoji != old) r else if (r.count <= 1) null else r.copy(count = r.count - 1, mine = false)
        }
    }
    if (emoji != null) {
        list = if (list.any { it.emoji == emoji }) {
            list.map { if (it.emoji == emoji) it.copy(count = it.count + 1, mine = true) else it }
        } else {
            list + ReactionCount(emoji, 1, true)
        }
    }
    return copy(reactions = list)
}

/** Мультивыбор (#10): переключить сообщение в наборе выбранных. */
internal fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id

/** #101: действия над одним выбранным сообщением в нижней панели. */
internal enum class MessageAction { REPLY, QUOTE, EDIT, COPY, PIN, RECEIPTS, REACTIONS, SAVE_MEDIA, OPEN_MEDIA }

/** #101: контекст доступности действий (кто автор, тип чата, права, закрепление, одно вложение). */
internal data class MessageActionContext(
    val isOwn: Boolean,
    val chatType: String?,
    val canPost: Boolean,
    val pinned: Boolean = false,
    val singleAttachment: Boolean = false
)

/** #101: какие действия доступны для сообщения; порядок — как кнопки в нижней панели. */
internal fun availableMessageActions(msg: MessageResponse, context: MessageActionContext): List<MessageAction> {
    if (msg.deleted) return emptyList()
    val actions = mutableListOf<MessageAction>()
    if (context.canPost) actions += MessageAction.REPLY
    // #160: цитата чужого сообщения — ответ + цитируемый текст в поле ввода.
    if (context.canPost && !context.isOwn && !msg.body.isNullOrBlank()) actions += MessageAction.QUOTE
    if (context.isOwn && context.chatType != "SECRET") actions += MessageAction.EDIT
    if (!msg.body.isNullOrBlank()) actions += MessageAction.COPY
    if (context.canPost) actions += MessageAction.PIN
    if (context.isOwn && context.chatType != "SELF") actions += MessageAction.RECEIPTS
    if (msg.reactions.isNotEmpty()) actions += MessageAction.REACTIONS
    if (msg.attachments.isNotEmpty()) actions += MessageAction.SAVE_MEDIA
    if (context.singleAttachment) actions += MessageAction.OPEN_MEDIA
    return actions
}

/** Цитата из сообщения, на которое отвечают, — так же, как её покажет сервер в [ReplyPreview]. */
internal fun MessageResponse.toReplyPreview(senderName: String?): ReplyPreview = ReplyPreview(
    id = id,
    senderId = senderId,
    senderDisplayName = senderName,
    body = body,
    kind = attachments.firstOrNull()?.kind,
    deleted = deleted
)

/** Одна строка цитаты: текст без разметки либо «Фото», «Голосовое сообщение»… */
internal fun replySnippet(context: Context, reply: ReplyPreview): String {
    if (reply.deleted) return context.getString(R.string.reply_deleted)
    val text = TextStyles.strip(reply.body?.lineSequence()?.firstOrNull()?.trim().orEmpty())
    if (text.isNotEmpty()) return text
    return context.getString(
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
