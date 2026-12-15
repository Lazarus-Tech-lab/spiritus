package ru.spiritus.notification.messaging;

import java.time.Instant;
import java.util.UUID;

/** Событие message.created из RabbitMQ (формат dto_message_response основного приложения). */
public record MessageCreatedEvent(
        UUID id,
        UUID chatId,
        UUID senderId,
        String body,
        Instant createdAt,
        Instant editedAt) {}
