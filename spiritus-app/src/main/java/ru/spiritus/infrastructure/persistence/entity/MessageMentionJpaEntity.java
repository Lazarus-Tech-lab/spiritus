package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/** Упоминание в сообщении (#25): таблица message_mentions (V9). */
@Entity
@Table(name = "message_mentions", uniqueConstraints = @UniqueConstraint(columnNames = {"message_id", "user_id"}))
public class MessageMentionJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MessageMentionJpaEntity() {}

    public MessageMentionJpaEntity(UUID id, UUID messageId, UUID userId, Instant createdAt) {
        this.id = id; this.messageId = messageId; this.userId = userId; this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public UUID getUserId() { return userId; }
    public Instant getCreatedAt() { return createdAt; }
}
