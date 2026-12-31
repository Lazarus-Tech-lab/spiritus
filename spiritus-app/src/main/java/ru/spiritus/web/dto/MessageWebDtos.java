package ru.spiritus.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO сообщений v3 (dto_send_message_request, dto_message_response, dto_forward_message_request, read-receipts). */
public final class MessageWebDtos {
    private MessageWebDtos() {}

    /** stickerId — один стикер вместо attachmentIds; для SECRET body — шифротекст, nonce обязателен, stickerId запрещён. clientNonce — ключ идемпотентности (#31): повтор возвращает уже созданное сообщение. */
    public record SendMessageRequest(
            String body,
            List<UUID> attachmentIds,
            UUID parentMessageId,
            UUID stickerId,
            String nonce,
            UUID replyToMessageId,
            String clientNonce,
            /** #160: фрагмент цитируемого сообщения (нужен replyToMessageId; ≤ 1024; не для SECRET) и смещение в его plain-тексте. */
            String quoteText,
            Integer quoteOffset,
            /** #424: тема форума, в которую отправить; null — «General» (в обычной группе должен быть null). */
            UUID topicId,
            /** #586: поделиться профилем — id пользователя; body сервер перезапишет на «@ник»; не для SECRET, без вложений/стикера/цитаты. */
            UUID contactUserId) {}

    /**
     * Цитата сообщения, на которое ответили (#8). body — null у удалённого; в SECRET — шифротекст (+nonce),
     * расшифровывает клиент. kind — вид первого вложения (PHOTO, VOICE, …) для подписи «Фото», «Голосовое».
     */
    public record ReplyPreview(
            UUID id,
            UUID senderId,
            String senderDisplayName,
            String body,
            String nonce,
            String kind,
            boolean deleted) {}

    /** Поставить реакцию (#9): один эмодзи; заменяет прежнюю реакцию пользователя на это сообщение. */
    public record ReactionRequest(@NotBlank String emoji) {}

    /** Реакция в ответе: эмодзи, сколько поставили, есть ли среди них я. */
    /** #408: userIds — кто поставил (≤ 3, свежие первыми); пусто — показывать число (много поставивших или пост канала). */
    public record ReactionResponse(String emoji, long count, boolean mine, List<UUID> userIds) {}

    /** Кто поставил реакцию (#59): пользователь + его эмодзи; avatarUrl — как в UserResponse. */
    public record ReactionUserResponse(UUID userId, String displayName, String username, String avatarUrl,
                                       String emoji, Instant createdAt) {}

    public record ForwardMessageRequest(@NotNull UUID sourceMessageId) {}

    public record EditMessageRequest(@NotBlank String body) {}

    /** Отметить чат прочитанным до момента; без upTo — до now. */
    public record MarkReadRequest(Instant upTo) {}

    /**
     * Удалённое сообщение: body=null, deleted=true.
     * nonce/expiresAt — SECRET; stickerId/stickerPackId — снапшот стикера;
     * readByMe/readCount/isReadByAll считаются по lastReadAt участников.
     */
    public record MessageResponse(
            UUID id,
            UUID chatId,
            UUID senderId,
            String body,
            UUID parentMessageId,
            UUID forwardedFromMessageId,
            UUID forwardedFromUserId,
            String forwardedFromNickname,
            Instant createdAt,
            Instant editedAt,
            Instant deletedAt,
            boolean deleted,
            long commentCount,
            long unreadCommentCount,
            String nonce,
            Instant expiresAt,
            UUID stickerId,
            UUID stickerPackId,
            boolean readByMe,
            long readCount,
            boolean isReadByAll,
            List<AttachmentWebDtos.AttachmentResponse> attachments,
            UUID replyToMessageId,
            ReplyPreview replyTo,
            List<ReactionResponse> reactions,
            /** #327: опрос или список задач (null — обычное сообщение). */
            PollResponse poll,
            /** #19: превью первой ссылки текста (null — нет/не построено; приходит позже через message.updated). */
            LinkPreviewResponse linkPreview,
            /** #465: итог звонка 1:1 для служебного бабла (null — обычное сообщение); body при этом — запасной текст. */
            CallInfo call,
            /** #160: цитата фрагмента ответа (null — цитаты нет; в SECRET всегда null). */
            String quoteText,
            Integer quoteOffset,
            /** #424: тема форума (null — «General» или чат без форума). */
            UUID topicId,
            /** #572: карточка-приглашение в группу/канал (null — обычное сообщение); body — запасной текст (название чата). */
            InviteInfo invite,
            /** #586: карточка контакта (null — обычное сообщение); имя/аватар — для получателя; body — запасной «@ник». */
            ContactInfo contact,
            /** #690: разметка кнопок бота/системы (inline_keyboard | keyboard | remove_keyboard | force_reply); null — нет. Хранится как есть. */
            com.fasterxml.jackson.databind.JsonNode replyMarkup,
            /** #690: сквозной порядковый номер сообщения в чате (1, 2, 3 …), выдаётся сервером. */
            long chatSeq,
            /** #700: сообщение отправлено человеком через inline-результат бота («via @bot»); null — обычное. */
            ViaBot viaBot) {}

    /** #700: бот, через которого отправлено сообщение. */
    public record ViaBot(UUID id, String username) {}

    /** #586: inContacts — пользователь в контактах получателя; avatarUrl null — нет аватара или скрыт приватностью. */
    public record ContactInfo(UUID userId, String username, String displayName, String avatarUrl,
                              Instant updatedAt, boolean inContacts,
                              /** #690: USER | BOT | SYSTEM. */ String kind, boolean isBot, boolean isSystem) {}

    /** #690: POST /api/chats/{c}/messages/{m}/callback. */
    public record CallbackRequest(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Size(max = 64) String data) {}

    /** #690: ответ бота на нажатие кнопки; все поля необязательны ({} — «ничего показывать»). */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public record CallbackAnswerResponse(String text, Boolean showAlert, String url) {}

    /** #690: команда бота для подсказок «/». */
    public record BotCommandResponse(UUID botUserId, String botUsername, String command, String description) {}

    /**
     * #572: адресное приглашение. chatType — GROUP | CHANNEL; status — PENDING | ACCEPTED | DECLINED | EXPIRED;
     * принять/отклонить может только inviteeId.
     */
    public record InviteInfo(UUID chatId, String chatType, String title, String avatarUrl, String role,
                             String status, Instant expiresAt, UUID inviteeId) {}

    /** #465: состояние звонка в бабле чата. state — RINGING | ACTIVE | ENDED; reason — DECLINED|CANCELLED|MISSED|BUSY|COMPLETED|FAILED. */
    public record CallInfo(UUID callId, String state, String reason, boolean video, long durationSec) {}

    /** #19: OpenGraph-превью; imageUrl — относительный путь (нужен токен), null — без картинки. */
    public record LinkPreviewResponse(String url, String title, String description, String siteName, String imageUrl) {}

    /** #327: вариант опроса / пункт списка: голоса, мой ли выбор, кто и когда отметил пункт. */
    public record PollOptionResponse(UUID id, String text, long votes, boolean chosen, UUID doneBy, Instant doneAt) {}

    /** #327: kind — POLL | CHECKLIST; voters — сколько человек проголосовало. */
    public record PollResponse(UUID id, String kind, String question, boolean multiple, boolean anonymous, boolean closed,
                               long voters, List<PollOptionResponse> options) {}

    /** #26: POST /api/chats/{chatId}/scheduled-messages. */
    public record ScheduledMessageRequest(@jakarta.validation.constraints.NotBlank String body,
                                          @jakarta.validation.constraints.NotNull java.time.Instant sendAt,
                                          UUID replyToMessageId, UUID topicId) {}

    /** #26: PATCH …/scheduled-messages/{id} — любое из полей. */
    public record ScheduledMessageUpdateRequest(String body, java.time.Instant sendAt) {}

    /** #26: отложенное сообщение. status: PENDING/SENDING/SENT/CANCELLED/FAILED. */
    public record ScheduledMessageResponse(UUID id, UUID chatId, String body, UUID replyToMessageId,
                                           UUID topicId, java.time.Instant sendAt, String status, UUID messageId,
                                           java.time.Instant createdAt) {}

    /** #327: POST /api/chats/{chatId}/polls. */
    public record CreatePollRequest(String kind, @jakarta.validation.constraints.NotBlank String question, List<String> options,
                                    boolean multiple, boolean anonymous, String clientNonce) {}

    /** #327: PUT …/poll/votes — мои варианты (пусто — отозвать голос). */
    public record PollVoteRequest(List<UUID> optionIds) {}

    /** #327: кто голосовал за вариант (только открытые опросы). */
    public record PollVotersResponse(UUID optionId, List<ReactionUserResponse> users) {}

    public record MessagePageResponse(List<MessageResponse> items, String nextCursor) {}

    /** #253: комментарии всех постов канала (новейшие первыми) и сами посты для группировки. */
    public record ChannelCommentsResponse(List<MessageResponse> items, List<MessageResponse> posts,
                                          String nextCursor, long unreadCount) {}

    /** #253: сводка по каналу для строки «Комментарии канала» в списке чатов (lastComment = null — комментариев нет). */
    public record CommentThreadResponse(UUID chatId, String title, MessageResponse lastComment, long unreadCount) {}

    public record ReaderInfoResponse(
            UUID userId,
            String username,
            String displayName,
            String avatarUrl,
            Instant lastReadAt) {}

    /** Кто прочитал сообщение: виден отправителю. */
    public record ReadReceiptsResponse(
            UUID messageId,
            List<ReaderInfoResponse> readBy,
            List<ReaderInfoResponse> unreadBy) {}
}
