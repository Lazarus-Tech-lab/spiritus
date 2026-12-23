package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #318: chat_backgrounds. */
@Entity
@Table(name = "chat_backgrounds")
public class ChatBackgroundJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "chat_id")
    private UUID chatId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String spec;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ChatBackgroundJpaEntity() {}

    public ChatBackgroundJpaEntity(UUID id, UUID userId, UUID chatId, String spec, Instant updatedAt) {
        this.id = id; this.userId = userId; this.chatId = chatId; this.spec = spec; this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getChatId() { return chatId; }
    public String getSpec() { return spec; }
    public Instant getUpdatedAt() { return updatedAt; }
}
