package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notifications", uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"message_id", "recipient_id"}))
public class NotificationJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(nullable = false, length = 32)
    private String type;

    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected NotificationJpaEntity() {}

    public NotificationJpaEntity(UUID id, UUID recipientId, UUID chatId, UUID messageId, String type, boolean read, Instant createdAt) {
        this.id = id; this.recipientId = recipientId; this.chatId = chatId; this.messageId = messageId;
        this.type = type; this.read = read; this.createdAt = createdAt;
    }
    public UUID getId() { return id; }
    public UUID getRecipientId() { return recipientId; }
    public UUID getChatId() { return chatId; }
    public UUID getMessageId() { return messageId; }
    public String getType() { return type; }
    public boolean isRead() { return read; }
    public Instant getCreatedAt() { return createdAt; }
}
