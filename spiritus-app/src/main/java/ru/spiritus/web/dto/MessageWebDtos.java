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
            String clientNonce) {}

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
    public record ReactionResponse(String emoji, long count, boolean mine) {}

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
            List<ReactionResponse> reactions) {}

    public record MessagePageResponse(List<MessageResponse> items, String nextCursor) {}

    public record ReaderInfoResponse(
            UUID userId,
            String username,
            String displayName,
            String avatarUrl,
            Instant lastReadAt,
            /** #247: версия профиля (users.updated_at) — клиент сбрасывает по ней кэш аватарки. */
            Instant updatedAt) {}

    /** Кто прочитал сообщение: виден отправителю. */
    public record ReadReceiptsResponse(
            UUID messageId,
            List<ReaderInfoResponse> readBy,
            List<ReaderInfoResponse> unreadBy) {}
}
