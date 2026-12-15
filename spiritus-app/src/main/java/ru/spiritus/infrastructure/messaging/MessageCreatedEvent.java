package ru.spiritus.infrastructure.messaging;

import ru.spiritus.domain.Message;

import java.time.Instant;
import java.util.UUID;

/** Payload события message.created (формат dto_message_response), публикуется в RabbitMQ после коммита. */
public record MessageCreatedEvent(
        UUID id,
        UUID chatId,
        UUID senderId,
        String body,
        Instant createdAt,
        Instant editedAt) {

    public static MessageCreatedEvent from(Message message) {
        return new MessageCreatedEvent(
                message.getId(), message.getChatId(), message.getSenderId(),
                message.isDeleted() ? null : message.getBody(),
                message.getCreatedAt(), message.getEditedAt());
    }
}
