package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Маппинг notifications в app: cleanup истекших SECRET-сообщений и пометка прочитанными при markRead. */
@Entity
@Table(name = "notifications")
public class NotificationJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "message_id")
    private UUID messageId;

    // Остальные колонки таблицы (пишет spiritus-notification): маппинг нужен для
    // UPDATE is_read при прочтении чата и для схемы в тестах (H2, create-drop).
    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "type", nullable = false, length = 32)
    private String type;

    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(name = "created_at", nullable = false)
    private java.time.Instant createdAt;

    protected NotificationJpaEntity() {}

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
}
