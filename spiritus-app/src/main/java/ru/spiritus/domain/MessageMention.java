package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Упоминание пользователя в сообщении (#25): строка на пару (messageId, userId).
 * Создаётся разбором открытого текста при отправке/правке/пересылке (см. MentionParser);
 * в SECRET-чатах сервер видит только шифротекст, поэтому упоминаний там нет.
 */
public class MessageMention {
    private final UUID id;
    private final UUID messageId;
    private final UUID userId;
    private final Instant createdAt;

    public MessageMention(UUID id, UUID messageId, UUID userId, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.messageId = Objects.requireNonNull(messageId, "messageId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static MessageMention create(UUID messageId, UUID userId) {
        return new MessageMention(UUID.randomUUID(), messageId, userId, Instant.now());
    }

    public static MessageMention create(UUID messageId, UUID userId, Instant createdAt) {
        return new MessageMention(UUID.randomUUID(), messageId, userId, createdAt);
    }

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public UUID getUserId() { return userId; }
    public Instant getCreatedAt() { return createdAt; }
}
