package ru.spiritus.android.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Wire DTOs mirroring spiritus-app/web/dto and spiritus-notification web DTOs.
// Ids and timestamps stay Strings (UUID / ISO-8601 Instant on the server):
// ISO strings sort lexicographically, which matches chronological order.

/** #28: отложенное сообщение (только текст). */
@Serializable
data class ScheduledMessageResponse(
    val id: String,
    val chatId: String,
    val body: String? = null,
    val replyToMessageId: String? = null,
    val sendAt: String,
    val status: String? = null,
    val messageId: String? = null,
    val createdAt: String? = null,
    val topicId: String? = null
)

@Serializable
data class ScheduledMessageRequest(
    val body: String,
    val sendAt: String,
    val replyToMessageId: String? = null,
    val topicId: String? = null
)

@Serializable
data class ScheduledMessagePatch(
    val body: String? = null,
    val sendAt: String? = null
)

@Serializable
data class ErrorResponse(
    val code: String? = null,
    val message: String? = null,
    val details: List<String>? = null,
    val timestamp: String? = null,
    val path: String? = null
)

@Serializable
data class AuthResponse(
    val id: String,
    val username: String,
    val displayName: String,
    val accessToken: String,
    val tokenType: String? = null,
    val expiresIn: Long? = null
)

@Serializable
data class RegisterRequest(
    val username: String,
    val displayName: String,
    val password: String,
    val deviceName: String? = null
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    val deviceName: String? = null
)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class SessionResponse(
    val id: String,
    val userId: String? = null,
    val deviceName: String? = null,
    val userAgent: String? = null,
    val ipAddress: String? = null,
    val lastActivityAt: String? = null,
    val expiresAt: String? = null,
    val createdAt: String? = null,
    val current: Boolean = false
)

@Serializable
data class UserResponse(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val statusText: String? = null,
    val online: Boolean = false,
    val lastSeenAt: String? = null,
    val updatedAt: String? = null,
    /** #333: настоящее имя, если я переименовал этого пользователя. */
    val realDisplayName: String? = null,
    /** #504: этот пользователь в моих контактах. */
    val inContacts: Boolean = false,
    /** #334: «Исполнитель — Трек», если пользователь слушает музыку и мне видно. */
    val nowPlaying: String? = null,
    /** #690: USER / BOT / SYSTEM; isBot/isSystem — производные флаги сервера. */
    val kind: String = "USER",
    val isBot: Boolean = false,
    val isSystem: Boolean = false,
    /** #710: описание бота (/setdescription); null для не-ботов и ботов без описания. */
    val botDescription: String? = null,
)

/** #334: тело PUT /api/users/me/presence/music. */
@Serializable
data class NowPlayingRequest(val artist: String, val title: String)

/** #504: страница списка контактов. */
@Serializable
data class ContactPage(val items: List<UserResponse> = emptyList(), val nextCursor: String? = null)

@Serializable
data class UpdateProfileRequest(
    val displayName: String? = null,
    val statusText: String? = null
)

@Serializable
data class ChatFolderResponse(
    val id: String,
    val userId: String? = null,
    val title: String,
    val color: String? = null,
    val sortOrder: Int? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val chatCount: Long = 0
)

@Serializable
data class ChatFolderRequest(
    val title: String,
    val color: String? = null,
    val sortOrder: Int? = null
)

@Serializable
data class ParticipantResponse(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val statusText: String? = null,
    val online: Boolean = false,
    val lastSeenAt: String? = null,
    val role: String? = null,
    val joinedAt: String? = null,
    /** Профиль пользователя участнику (#48): версия для сброса кэша аватарки (AvatarCircle version). */
    val updatedAt: String? = null,
    /** #333: настоящее имя, если я переименовал этого пользователя. */
    val realDisplayName: String? = null,
    /** #349: до какого момента участник прочитал чат (для меня — с чего открывать чат). */
    val lastReadAt: String? = null,
    /** #334: «Исполнитель — Трек», если участник слушает музыку и мне видно. */
    val nowPlaying: String? = null,
    /** #690: USER / BOT / SYSTEM. */
    val kind: String = "USER",
    val isBot: Boolean = false,
    val isSystem: Boolean = false,
    /** #710: описание бота (/setdescription); null для не-ботов и ботов без описания. */
    val botDescription: String? = null,
    /** #752: ограничения, выданные ботом-админом (restrictChatMember); null — без ограничений. */
    val restrictions: ParticipantRestrictions? = null,
)

/** #752: права участника; false = запрещено. [untilDate] — ISO-время окончания, null = навсегда. */
@Serializable
data class ParticipantRestrictions(
    val canSendMessages: Boolean = true,
    val canSendMedia: Boolean = true,
    val canSendPolls: Boolean = true,
    val canSendOther: Boolean = true,
    val untilDate: String? = null,
)

@Serializable
data class AttachmentResponse(
    val id: String,
    val messageId: String? = null,
    val uploaderId: String? = null,
    val kind: String? = null,
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long = 0,
    val durationSec: Int? = null,
    val stickerId: String? = null,
    val stickerPackId: String? = null,
    val processingStatus: String? = null,
    val processedContentType: String? = null,
    val processedSizeBytes: Long? = null,
    val createdAt: String? = null,
    /** Форма волны голосового: base64 от ≤100 байт громкости 0..255 (с бэкенда 1.2.0). */
    val waveform: String? = null,
    /** #351: голосовое/кружок прослушано мной (на всех устройствах) и кем-то кроме отправителя. */
    val listenedByMe: Boolean? = null,
    val listened: Boolean? = null,
    /** #371: расшифровка голосового (null — не запрашивали). */
    val transcription: TranscriptionResponse? = null
) {
    /** #167: отправлено «как файл» — показываем документом, даже если внутри картинка/видео. */
    val isDocument: Boolean get() = kind == "DOCUMENT"
    val isImage: Boolean get() = kind == "IMAGE" || (!isDocument && contentType.startsWith("image/"))
    val isVoice: Boolean get() = kind == "VOICE"
    val isAudio: Boolean get() = kind == "AUDIO" || kind == "VOICE" || (!isDocument && contentType.startsWith("audio/"))
    val isVideo: Boolean get() = kind == "VIDEO" || kind == "VIDEO_MESSAGE" || (!isDocument && contentType.startsWith("video/"))
    val isSticker: Boolean get() = kind == "STICKER" || stickerId != null
}

@Serializable
data class MessageResponse(
    val id: String,
    val chatId: String,
    val senderId: String,
    val body: String? = null,
    val parentMessageId: String? = null,
    val forwardedFromMessageId: String? = null,
    val forwardedFromUserId: String? = null,
    val forwardedFromNickname: String? = null,
    val createdAt: String,
    val editedAt: String? = null,
    val deletedAt: String? = null,
    val deleted: Boolean = false,
    val commentCount: Long = 0,
    /** #83: непрочитанные комментарии под постом канала (0 — показываем прежнее общее число). */
    val unreadCommentCount: Long = 0,
    val nonce: String? = null,
    val expiresAt: String? = null,
    val stickerId: String? = null,
    val stickerPackId: String? = null,
    val readByMe: Boolean = false,
    val readCount: Long = 0,
    val isReadByAll: Boolean = false,
    val attachments: List<AttachmentResponse> = emptyList(),
    /** Ответ на сообщение (#8): id и цитата (null — сообщение, на которое ответили, исчезло). */
    val replyToMessageId: String? = null,
    val replyTo: ReplyPreview? = null,
    /** #160: цитируемый фрагмент оригинала и его смещение в plain-тексте оригинала. */
    val quoteText: String? = null,
    val quoteOffset: Int? = null,
    /** Реакции (#9): по эмодзи — сколько и есть ли моя. */
    val reactions: List<ReactionCount> = emptyList(),
    /** #327: опрос или список задач. */
    val poll: PollResponse? = null,
    /** #19: превью первой ссылки (приходит позже, по message.updated). */
    val linkPreview: LinkPreviewResponse? = null,
    /** #465: итог звонка 1:1 (служебный бабл); body — запасной текст. */
    val call: CallInfo? = null,
    /** #424: тема форума-группы (null — General и обычные чаты). */
    val topicId: String? = null,
    /** #572: карточка-приглашение в группу/канал; body — запасной текст (название). */
    val invite: InviteInfo? = null,
    /** #586: сообщение-контакт (имя/аватар уже с учётом приватности и моих переименований); body — «@ник». */
    val contact: ContactInfo? = null,
    /** #690: inline-клавиатура бота (сырой JSON, разбирается в UI). */
    val replyMarkup: JsonObject? = null,
    /** #690: сквозной номер сообщения в чате. */
    val chatSeq: Long? = null,
    /** #700: сообщение отправлено через inline-результат бота («via @bot»). */
    val viaBot: ViaBot? = null
) {
    /**
     * Сообщение без текста, вложений и стикера, которое не удалено: клиент не знает, как его
     * показать (новый тип от более свежего сервера/клиента) — рисуем заглушку (#153).
     */
    val isUnsupported: Boolean
        get() = !deleted && body.isNullOrBlank() && attachments.isEmpty() && stickerId == null && call == null && invite == null && contact == null

    /** Моя реакция на сообщение, если есть (у пользователя она одна). */
    val myReaction: String? get() = reactions.firstOrNull { it.mine }?.emoji
    val isSecret: Boolean get() = nonce != null
}

/** #84: состояние дозагрузки файла частями. */
@Serializable
data class UploadStatusResponse(
    val uploadId: String,
    val receivedSize: Long = 0,
    val totalSize: Long = 0,
    val status: String? = null
)

/** #84: старт дозагрузки (те же метаданные, что у multipart-загрузки). */
@Serializable
data class StartUploadRequest(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val kind: String? = null,
    val durationSec: Int? = null,
    val waveform: String? = null
)

/** #697: версия клиента для заметок «Что нового». */
@Serializable
data class AppVersionRequest(val platform: String, val version: String)

/** #733: заметки «Что нового» для диалога обновления (склейка версий собрана сервером; null — заметок нет). */
@Serializable
data class ReleaseNotesResponse(val text: String? = null)

/** #697: настройки уведомлений пользователя (не путать с настройками чата). */
@Serializable
data class UserNotificationSettings(val releaseNotesOptOut: Boolean = false)

/** #85: null-поля не отправляются (encodeDefaults=false) — сервер их не меняет; muted=false снимает mute. */
@Serializable
data class ChatNotificationSettingsRequest(
    val muted: Boolean? = null,
    val mutedUntil: String? = null,
    val preview: Boolean? = null,
    val sound: Boolean? = null,
    val vibrate: Boolean? = null
)

@Serializable
data class ReactionCount(
    val emoji: String,
    val count: Long = 0,
    val mine: Boolean = false,
    /** #408: кто поставил (≤ 3, свежие первыми); пусто — показывать число (много поставивших или пост канала). */
    val userIds: List<String> = emptyList(),
)

@Serializable
data class ReactionRequest(val emoji: String)

/** Кто поставил реакцию (#59): пользователь + его эмодзи. */
@Serializable
data class ReactionUserResponse(
    val userId: String,
    val displayName: String? = null,
    val username: String? = null,
    val avatarUrl: String? = null,
    val emoji: String? = null,
    val createdAt: String? = null
)

/** Цитата сообщения, на которое ответили (#8). В SECRET body — шифротекст с nonce. */
@Serializable
data class ReplyPreview(
    val id: String,
    val senderId: String,
    val senderDisplayName: String? = null,
    val body: String? = null,
    val nonce: String? = null,
    val kind: String? = null,
    val deleted: Boolean = false
)

@Serializable
data class MessagePageResponse(
    val items: List<MessageResponse> = emptyList(),
    val nextCursor: String? = null
)

/** #253: лента всех комментариев канала для администраторов: [items] — новейшие первыми, [posts] — их посты. */
@Serializable
data class ChannelCommentsResponse(
    val items: List<MessageResponse> = emptyList(),
    val posts: List<MessageResponse> = emptyList(),
    val nextCursor: String? = null,
    val unreadCount: Long = 0
)

/** #253: строка «Комментарии канала» в списке чатов. */
@Serializable
data class CommentThreadResponse(
    val chatId: String,
    val title: String? = null,
    val lastComment: MessageResponse? = null,
    val unreadCount: Long = 0
)

@Serializable
data class ChatResponse(
    val id: String,
    val type: String,
    val title: String? = null,
    /** #82: описание и аватарка GROUP/CHANNEL (в остальных типах сервер присылает null). */
    val description: String? = null,
    val avatarUrl: String? = null,
    val allowComments: Boolean = false,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val participants: List<ParticipantResponse> = emptyList(),
    val lastMessage: MessageResponse? = null,
    val unreadCount: Long = 0,
    /** Непрочитанные упоминания меня в чате (#25): отдельный бейдж «@N» в списке. */
    val mentionUnreadCount: Long = 0,
    val role: String? = null,
    val chatFolderId: String? = null,
    /** #405: фон чата от администратора (JSON фона) и отключил ли я его у себя. */
    val wallpaper: String? = null,
    val wallpaperHidden: Boolean = false,
    // ---- #7/#85: мои настройки чата ----
    val mutedUntil: String? = null,
    val pinnedAt: String? = null,
    val notifyPreview: Boolean = true,
    val notifySound: Boolean = true,
    val notifyVibrate: Boolean = true,
    /** #7: закреплённое сообщение в шапке (одно на чат). */
    val pinnedMessage: MessageResponse? = null,
    /** #424: группа работает как форум (темы). */
    val forum: Boolean = false
) {
    fun isMuted(now: java.time.Instant = java.time.Instant.now()): Boolean =
        mutedUntil?.let { runCatching { java.time.Instant.parse(it) }.getOrNull()?.isAfter(now) } == true

    val isPinned: Boolean get() = pinnedAt != null
    /** Display title: DIRECT/SELF chats derive it from the other participant. */
    fun displayTitle(selfId: String?): String = when (type) {
        "SELF" -> title?.takeIf { it.isNotBlank() } ?: ""
        "DIRECT", "SECRET" -> participants.firstOrNull { it.userId != selfId }?.displayName
            ?: title ?: ""
        else -> title ?: participants.firstOrNull()?.displayName ?: ""
    }

    fun otherParticipant(selfId: String?): ParticipantResponse? =
        participants.firstOrNull { it.userId != selfId }

    fun selfParticipant(selfId: String?): ParticipantResponse? =
        participants.firstOrNull { it.userId == selfId }

    /** #752: мои ограничения в этом чате (null — нет). */
    fun myRestrictions(selfId: String?): ParticipantRestrictions? = selfParticipant(selfId)?.restrictions

    val canPost: Boolean
        get() = when (type) {
            "CHANNEL" -> role in setOf("OWNER", "ADMIN", "POSTER")
            else -> true
        }
    val canComment: Boolean
        get() = type == "CHANNEL" && allowComments
}

@Serializable
data class ChatPageResponse(
    val items: List<ChatResponse> = emptyList(),
    val nextCursor: String? = null
)

@Serializable
data class CreateChatRequest(
    val type: String,
    val title: String? = null,
    val allowComments: Boolean? = null,
    val participantIds: List<String>? = null,
    val posterIds: List<String>? = null,
    val subscriberIds: List<String>? = null
)

/** #30: ссылки-приглашения. */
@Serializable
data class CreateInviteLinkRequest(val expiresAt: String? = null, val usageLimit: Int? = null)

@Serializable
data class InviteLinkResponse(
    val id: String,
    val token: String,
    val expiresAt: String? = null,
    val usageLimit: Int? = null,
    val usageCount: Int = 0,
    val revoked: Boolean = false,
    val createdBy: String? = null,
    val createdAt: String? = null,
)

@Serializable
data class InviteLinkPreview(
    val chatId: String,
    val type: String,
    val title: String? = null,
    val avatarUrl: String? = null,
    val participantsCount: Int = 0,
    val alreadyMember: Boolean = false,
)

@Serializable
data class AddParticipantRequest(
    val userId: String,
    val role: String? = null
)

@Serializable
data class SetParticipantRoleRequest(val role: String)

@Serializable
data class ChannelSettingsRequest(val allowComments: Boolean)

/** #82: описание чата (пустая строка очищает). */
@Serializable
data class ChatProfileRequest(val description: String)

@Serializable
data class AssignChatFolderRequest(val folderId: String? = null)

@Serializable
data class SendMessageRequest(
    val body: String? = null,
    val attachmentIds: List<String>? = null,
    val parentMessageId: String? = null,
    val stickerId: String? = null,
    val nonce: String? = null,
    val replyToMessageId: String? = null,
    /** #31: ключ идемпотентности очереди исходящих — повтор возвращает уже созданное сообщение. */
    val clientNonce: String? = null,
    /** #160: цитируемый фрагмент чужого сообщения (нужен replyToMessageId; в SECRET не отправляется). */
    val quoteText: String? = null,
    val quoteOffset: Int? = null,
    /** #424: тема форума (null — General / обычный чат). */
    val topicId: String? = null,
    /** #586: поделиться профилем — сервер сам ставит body = «@ник». */
    val contactUserId: String? = null
)

/** #424: тема форума-группы. */
@Serializable
data class TopicResponse(
    val id: String,
    val title: String,
    val iconColor: String? = null,
    val iconEmoji: String? = null,
    val general: Boolean = false,
    val closed: Boolean = false,
    val createdBy: String? = null,
    val lastMessage: MessageResponse? = null,
    val unreadCount: Long = 0,
    val lastMessageAt: String? = null,
    /** #621: ISO Instant до которого тема замьючена для меня; null — уведомления включены. */
    val mutedUntil: String? = null
)

@Serializable
data class TopicNotificationsRequest(val muted: Boolean, val mutedUntil: String? = null)

@Serializable
data class CreateTopicRequest(val title: String, val iconColor: String? = null, val iconEmoji: String? = null)

@Serializable
data class UpdateTopicRequest(
    val title: String? = null,
    val iconColor: String? = null,
    val iconEmoji: String? = null,
    val closed: Boolean? = null
)

@Serializable
data class ForumRequest(val enabled: Boolean)

@Serializable
data class ForwardMessageRequest(val sourceMessageId: String)

@Serializable
data class EditMessageRequest(val body: String)

@Serializable
data class MarkReadRequest(val upTo: String? = null)

/** UnifiedPush (#11): endpoint дистрибьютора, который он выдал при регистрации. */
@Serializable
data class PushRegistrationRequest(
    val endpoint: String,
    val distributor: String? = null
)

/** Единый формат DTO между Android и spiritus-app — см. web/dto/UserWebDtos.java. */
@Serializable
data class PushRegistrationResponse(
    val id: String,
    val endpoint: String,
    val distributor: String? = null,
    val createdAt: String? = null
)

@Serializable
data class AdminSettingsResponse(
    val key: String? = null,
    val maxUploadSizeMb: Int? = null,
    val updatedBy: String? = null,
    val updatedAt: String? = null
)

@Serializable
data class UpdateAdminSettingsRequest(val maxUploadSizeMb: Int)

/** Payload of the SSE `notification.created` event (spiritus-notification). */
/**
 * Лёгкое событие из SSE (#4, #48): message.created, message.updated, message.deleted,
 * message.reactions, chat.read, chat.typing, chat.updated, user.updated.
 * Тела сообщения нет — изменённое сообщение клиент подтягивает по REST.
 * Для user.updated chatId=null, actorId — сам изменившийся пользователь.
 */
@Serializable
data class ChatEventPayload(
    val type: String,
    val chatId: String? = null,
    val actorId: String,
    val messageId: String? = null,
    val at: String? = null
) {
    companion object {
        /** Новое сообщение (#48): приходит только автору — его другим устройствам. */
        const val MESSAGE_CREATED = "message.created"
        const val MESSAGE_UPDATED = "message.updated"
        const val MESSAGE_DELETED = "message.deleted"
        /** Реакции на сообщение изменились (#9). */
        const val MESSAGE_REACTIONS = "message.reactions"
        const val CHAT_READ = "chat.read"
        const val CHAT_TYPING = "chat.typing"
        /** Чат изменён (#48): создание/участники/роли/настройки/папка — перечитать список и чат. */
        const val CHAT_UPDATED = "chat.updated"
        /** Профиль изменён (#48): свой — перечитать /users/me; собеседника — перечитать чаты с ним. */
        const val USER_UPDATED = "user.updated"
        /** #424: темы форума изменились — перечитать список тем. */
        const val CHAT_TOPICS = "chat.topics"
        val ALL = setOf(CHAT_TOPICS, MESSAGE_CREATED, MESSAGE_UPDATED, MESSAGE_DELETED, MESSAGE_REACTIONS, CHAT_READ, CHAT_TYPING, CHAT_UPDATED, USER_UPDATED)
    }
}

@Serializable
data class NotificationPayload(
    val id: String? = null,
    val recipientId: String? = null,
    val chatId: String? = null,
    val messageId: String? = null,
    val type: String? = null,
    @SerialName("isRead") val read: Boolean = false,
    val createdAt: String? = null,
    /** #25: меня упомянули в этом сообщении — системное уведомление даже мимо настроек типа. */
    val mentioned: Boolean = false,
    /** #7/#85: чат замьючен у меня — системное уведомление не показываем (непрочитанное в списке остаётся). */
    val muted: Boolean = false
)


@Serializable
data class StickerPackResponse(
    val id: String,
    val ownerId: String? = null,
    val title: String,
    val description: String? = null,
    val previewStickerId: String? = null,
    val isPublic: Boolean = false,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val stickerCount: Long = 0,
    val installedByMe: Boolean = false,
    /** #319: STICKER | EMOJI (свои смайлики). */
    val kind: String = "STICKER",
)

@Serializable
data class StickerResponse(
    val id: String,
    val packId: String,
    val contentType: String? = null,
    val sizeBytes: Long = 0,
    val width: Int? = null,
    val height: Int? = null,
    val emoji: String? = null,
    val name: String? = null,
    val emojis: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val sortOrder: Int? = null,
    val createdAt: String? = null,
    /** #511: ревизия контента; входит в ключ кэша (id+rev) и в `?v=` URL. */
    val rev: Int = 0
)

@Serializable
data class StickerPackDetailResponse(
    val pack: StickerPackResponse,
    val stickers: List<StickerResponse> = emptyList()
)

@Serializable
data class ReorderPacksRequest(val packIds: List<String>)

@Serializable
data class ReorderStickersRequest(val stickerIds: List<String>)

@Serializable
data class CreateStickerPackRequest(
    val title: String,
    val description: String? = null,
    val isPublic: Boolean? = null,
    /** #319: STICKER | EMOJI. */
    val kind: String? = null,
)

@Serializable
data class UpdateStickerRequest(
    val name: String? = null,
    val emojis: List<String>? = null,
    val keywords: List<String>? = null
)

@Serializable
data class UpdateStickerPackRequest(
    val title: String? = null,
    val description: String? = null,
    val previewStickerId: String? = null,
    val isPublic: Boolean? = null
)

@Serializable
data class ReaderInfoResponse(
    val userId: String,
    val username: String? = null,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val lastReadAt: String? = null
)

@Serializable
data class ReadReceiptsResponse(
    val messageId: String? = null,
    val readBy: List<ReaderInfoResponse> = emptyList(),
    val unreadBy: List<ReaderInfoResponse> = emptyList()
)

/** #318: фон чата пользователя (chatId null — общий); spec — JSON ChatBackgroundSpec. */
@Serializable
data class ChatBackgroundResponse(
    val chatId: String? = null,
    val spec: String,
    val updatedAt: String? = null,
)

@Serializable
data class ChatBackgroundRequest(val spec: String)

/** #405: отключить/вернуть фон чата от администратора у себя. */
@Serializable
data class WallpaperHiddenRequest(val hidden: Boolean)

/** #331: фото профиля из истории (url — /api/public/avatars/{userId}/photos/{id}). */
@Serializable
data class UserPhotoResponse(val id: String, val url: String, val createdAt: String? = null)

/** #332: кто видит фото профиля (EVERYBODY + deny* | NOBODY + allow*) и публичное фото. */
@Serializable
data class AvatarPrivacyResponse(
    val visibility: String = "EVERYBODY",
    val allowUserIds: List<String> = emptyList(),
    val denyUserIds: List<String> = emptyList(),
    val allowChatIds: List<String> = emptyList(),
    val denyChatIds: List<String> = emptyList(),
    val publicPhotoUrl: String? = null,
)

@Serializable
data class AvatarPrivacyRequest(
    val visibility: String,
    val allowUserIds: List<String>,
    val denyUserIds: List<String>,
    val allowChatIds: List<String>,
    val denyChatIds: List<String>,
)

/** #333: своё имя для пользователя (null/пусто — настоящее). */
@Serializable
data class ContactNameRequest(val displayName: String?)

/** #504: добавить в контакты (имя необязательно — заодно ставит своё имя). */
@Serializable
data class AddContactRequest(val name: String? = null)
/** #327: вариант опроса / пункт списка. */
@Serializable
data class PollOptionResponse(
    val id: String,
    val text: String,
    val votes: Long = 0,
    val chosen: Boolean = false,
    val doneBy: String? = null,
    val doneAt: String? = null,
)

/** #19: OpenGraph-превью ссылки; imageUrl — путь на сервере (нужен токен), null — без картинки. */
@Serializable
data class LinkPreviewResponse(
    val url: String,
    val title: String? = null,
    val description: String? = null,
    val siteName: String? = null,
    val imageUrl: String? = null
)

/** #327: kind — POLL | CHECKLIST. */
@Serializable
data class PollResponse(
    val id: String,
    val kind: String = "POLL",
    val question: String,
    val multiple: Boolean = false,
    val anonymous: Boolean = false,
    val closed: Boolean = false,
    val voters: Long = 0,
    val options: List<PollOptionResponse> = emptyList(),
)

@Serializable
data class CreatePollRequest(
    val kind: String,
    val question: String,
    val options: List<String>,
    val multiple: Boolean,
    val anonymous: Boolean,
    val clientNonce: String? = null,
)

@Serializable
data class PollVoteRequest(val optionIds: List<String>)

@Serializable
data class PollVotersResponse(val optionId: String, val users: List<ReactionUserResponse> = emptyList())

/** #371: status — PENDING | DONE | FAILED. */
@Serializable
data class TranscriptionResponse(val status: String, val text: String? = null)

/** #464: ICE-сервер (STUN/TURN) для WebRTC; username/credential — только у TURN (временная учётка). */
@Serializable
data class IceServerDto(val urls: List<String> = emptyList(), val username: String? = null, val credential: String? = null)

/** #464: GET /api/calls/ice-servers; пустой список — TURN на сервере не настроен. */
@Serializable
data class IceServersResponse(val iceServers: List<IceServerDto> = emptyList(), val ttlSeconds: Long = 0)

/** #465: состояние звонка в бабле чата; state RINGING|ACTIVE|ENDED, reason DECLINED|CANCELLED|MISSED|BUSY|COMPLETED|FAILED. */
@Serializable
data class CallInfo(
    val callId: String,
    val state: String,
    val reason: String? = null,
    val video: Boolean = false,
    val durationSec: Long = 0
)

/**
 * #572: адресное приглашение в группу/канал. chatType GROUP|CHANNEL; status PENDING|ACCEPTED|DECLINED|EXPIRED;
 * принять/отклонить может только [inviteeId].
 */
@Serializable
data class InviteInfo(
    val chatId: String,
    val chatType: String,
    val title: String? = null,
    val avatarUrl: String? = null,
    val role: String? = null,
    val status: String = "PENDING",
    val expiresAt: String? = null,
    val inviteeId: String? = null
)

/** #586: карточка контакта в сообщении. inContacts — для получателя (после добавления перечитывается). */
@Serializable
data class ContactInfo(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val updatedAt: String? = null,
    val inContacts: Boolean = false,
    /** #690: USER / BOT / SYSTEM. */
    val kind: String = "USER",
    val isBot: Boolean = false,
    val isSystem: Boolean = false
)

/** #465: звонок 1:1. direction IN|OUT; peer — профиль собеседника (в истории и GET, в ответах переходов null). */
@Serializable
data class CallResponse(
    val id: String,
    val chatId: String,
    val peerUserId: String,
    val direction: String,
    val state: String,
    val reason: String? = null,
    val video: Boolean = false,
    val createdAt: String? = null,
    val answeredAt: String? = null,
    val endedAt: String? = null,
    val durationSec: Long = 0,
    val peer: UserResponse? = null
)

@Serializable
data class CallPage(val items: List<CallResponse> = emptyList(), val nextCursor: String? = null)

@Serializable
data class StartCallRequest(val chatId: String, val video: Boolean = false)

/** reason = "FAILED" — технический сбой. */
@Serializable
data class HangupCallRequest(val reason: String? = null)

@Serializable
data class CallSdpRequest(val sdp: String)

@Serializable
data class CallIceRequest(val candidate: String, val sdpMid: String? = null, val sdpMLineIndex: Int? = null)

/** #465: GET/PUT /api/users/me/privacy/calls; mode EVERYONE|CONTACTS|NOBODY. */
@Serializable
data class CallsPrivacy(val mode: String)

/**
 * #465: SSE-события звонков (имя события = type): call.incoming, call.accepted, call.ended, call.signal.
 * kind (OFFER|ANSWER|ICE) и sdp/candidate/sdpMid/sdpMLineIndex — только у call.signal; acceptedSessionId — у call.accepted.
 */
@Serializable
data class CallEvent(
    val type: String,
    val callId: String,
    val chatId: String? = null,
    val actorId: String? = null,
    val fromUserId: String? = null,
    val state: String? = null,
    val reason: String? = null,
    val video: Boolean = false,
    val acceptedSessionId: String? = null,
    val kind: String? = null,
    val sdp: String? = null,
    val candidate: String? = null,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int? = null,
    val at: String? = null
)

/** #371: возможности сервера. */
@Serializable
data class FeaturesResponse(val transcription: Boolean = false, val bots: Boolean = false)

/** #690: нажатие callback-кнопки бота. */
@Serializable
data class CallbackRequest(val data: String)

/** #690: ответ бота на нажатие кнопки (всплывашка/алерт/ссылка). */
@Serializable
data class CallbackAnswerResponse(
    val text: String? = null,
    val showAlert: Boolean = false,
    val url: String? = null
)

/** #690: команда бота для подсказки по «/». */
@Serializable
data class BotCommandResponse(
    val botUserId: String,
    val botUsername: String? = null,
    val command: String,
    val description: String? = null
)


/** #700: бот, через которого отправлено сообщение. */
@Serializable
data class ViaBot(val id: String, val username: String? = null)

/** #700: ответ на inline-запрос; пустой (inline выключен, таймаут) — только `results = []`. */
@Serializable
data class InlineAnswerResponse(
    val queryId: String? = null,
    val results: List<InlineResult> = emptyList(),
    val nextOffset: String? = null,
    val cacheTime: Int? = null,
    val switchPm: SwitchPm? = null
)

/** #700: текст статьи (RichMarkdown) и кнопки под сообщением. */
@Serializable
data class InlineArticleMessage(val text: String? = null, val replyMarkup: JsonObject? = null)

/** #700: результат inline-запроса; type: article|photo|gif|document|sticker (неизвестные типы клиент пропускает). */
@Serializable
data class InlineResult(
    val type: String,
    val id: String,
    val title: String? = null,
    val description: String? = null,
    /** Путь на нашем сервере; строить URL через [ApiClient.inlinePreviewUrl]. */
    val previewUrl: String? = null,
    val replyMarkup: JsonObject? = null,
    val message: InlineArticleMessage? = null,
    val width: Int? = null,
    val height: Int? = null,
    val caption: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val stickerId: String? = null
)

/** #700: кнопка «перейти в личку с ботом» над результатами. */
@Serializable
data class SwitchPm(val text: String, val startParameter: String? = null)

@Serializable
data class InlineSendRequest(
    val queryId: String,
    val resultId: String,
    val chatId: String,
    val topicId: String? = null,
    val replyToMessageId: String? = null
)

/** #700: inline-бот для подсказки в поле ввода. */
@Serializable
data class InlineBot(
    val botId: String,
    val username: String? = null,
    val displayName: String? = null,
    val placeholder: String? = null
)
