package ru.spiritus.notification.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Лёгкое событие из RabbitMQ (#4, #48): ключ chat.&lt;type&gt; или user.&lt;type&gt; —
 * message.updated, message.deleted, message.reactions, chat.read, chat.typing, chat.updated,
 * message.created, user.updated (для user.updated chatId=null).
 * recipientIds (#605) — необязательные явные получатели chat.updated при удалении чата/выходе.
 * Формат совпадает с ru.spiritus.application.port.out.ChatEvent основного приложения; в SSE уходит как есть.
 */
public record ChatEventMessage(String type, UUID chatId, UUID actorId, UUID messageId, Instant at,
                               @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                               List<UUID> recipientIds) {
    public ChatEventMessage(String type, UUID chatId, UUID actorId, UUID messageId, Instant at) {
        this(type, chatId, actorId, messageId, at, null);
    }

    /** #605: копия без recipientIds — в SSE уходит прежний payload. */
    public ChatEventMessage withoutRecipients() {
        return new ChatEventMessage(type, chatId, actorId, messageId, at, null);
    }

    public static final String CHAT_TYPING = "chat.typing";
    public static final String MESSAGE_CREATED = "message.created";
    public static final String CHAT_UPDATED = "chat.updated";
    public static final String USER_UPDATED = "user.updated";
}
