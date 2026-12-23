package ru.spiritus.android.ui

import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReplyPreview

/* Действия над сообщением (#10, #101) и ответ (#8) — без UI. */

/** Мультивыбор (#10): переключить сообщение в наборе выбранных. */
fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id

/** #101: действия над одним выбранным сообщением в нижней панели. */
enum class MessageAction { REPLY, QUOTE, EDIT, COPY, PIN, RECEIPTS, REACTIONS, SAVE_MEDIA, OPEN_MEDIA }

/** #101: контекст доступности действий (кто автор, тип чата, права, закрепление, одно вложение). */
data class MessageActionContext(
    val isOwn: Boolean,
    val chatType: String?,
    val canPost: Boolean,
    val pinned: Boolean = false,
    val singleAttachment: Boolean = false
)

/**
 * #274: можно ли удалить сообщение — своё всегда; чужое — владелец или администратор группы/канала
 * (как проверяет сервер, MessageService.requireCanDelete).
 */
fun canDeleteMessage(msg: MessageResponse, selfId: String?, chatType: String?, role: String?): Boolean {
    if (msg.deleted) return false
    if (selfId != null && msg.senderId == selfId) return true
    return (chatType == "GROUP" || chatType == "CHANNEL") && (role == "OWNER" || role == "ADMIN")
}

/** #101: какие действия доступны для сообщения; порядок — как кнопки в нижней панели. */
fun availableMessageActions(msg: MessageResponse, context: MessageActionContext): List<MessageAction> {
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
fun MessageResponse.toReplyPreview(senderName: String?): ReplyPreview = ReplyPreview(
    id = id,
    senderId = senderId,
    senderDisplayName = senderName,
    body = body,
    kind = attachments.firstOrNull()?.kind,
    deleted = deleted
)
