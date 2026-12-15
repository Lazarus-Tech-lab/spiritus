package ru.spiritus.notification.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: Notification. Без Spring/JPA. */
public class Notification {
    public static final String TYPE_MESSAGE_CREATED = "message.created";

    private UUID id;
    private UUID recipientId;
    private UUID chatId;
    private UUID messageId;
    private String type;
    private boolean read;
    private Instant createdAt;

    public Notification(UUID id, UUID recipientId, UUID chatId, UUID messageId, String type, boolean read, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.recipientId = Objects.requireNonNull(recipientId, "recipientId");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.messageId = messageId;
        this.type = Objects.requireNonNull(type, "type");
        this.read = read;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static Notification create(UUID recipientId, UUID chatId, UUID messageId) {
        return new Notification(UUID.randomUUID(), recipientId, chatId, messageId,
                TYPE_MESSAGE_CREATED, false, Instant.now());
    }

    public UUID getId() { return id; }
    public UUID getRecipientId() { return recipientId; }
    public UUID getChatId() { return chatId; }
    public UUID getMessageId() { return messageId; }
    public String getType() { return type; }
    public boolean isRead() { return read; }
    public Instant getCreatedAt() { return createdAt; }
}
