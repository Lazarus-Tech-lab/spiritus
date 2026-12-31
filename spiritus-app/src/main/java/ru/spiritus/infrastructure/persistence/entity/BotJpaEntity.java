package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #690: расширение users для ботов. */
@Entity
@Table(name = "bots")
public class BotJpaEntity {
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(name = "token_hash", columnDefinition = "TEXT")
    private String tokenHash;

    @Column(length = 512)
    private String description;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "inline_enabled", nullable = false)
    private boolean inlineEnabled;

    @Column(name = "inline_placeholder", length = 64)
    private String inlinePlaceholder;

    protected BotJpaEntity() {}

    public BotJpaEntity(UUID userId, UUID ownerId, String tokenHash, String description, Instant createdAt, Instant updatedAt,
                        boolean inlineEnabled, String inlinePlaceholder) {
        this(userId, ownerId, tokenHash, description, createdAt, updatedAt);
        this.inlineEnabled = inlineEnabled; this.inlinePlaceholder = inlinePlaceholder;
    }
    public boolean isInlineEnabled() { return inlineEnabled; }
    public String getInlinePlaceholder() { return inlinePlaceholder; }

    public BotJpaEntity(UUID userId, UUID ownerId, String tokenHash, String description, Instant createdAt, Instant updatedAt) {
        this.userId = userId; this.ownerId = ownerId; this.tokenHash = tokenHash;
        this.description = description; this.createdAt = createdAt; this.updatedAt = updatedAt;
    }
    public UUID getUserId() { return userId; }
    public UUID getOwnerId() { return ownerId; }
    public String getTokenHash() { return tokenHash; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
