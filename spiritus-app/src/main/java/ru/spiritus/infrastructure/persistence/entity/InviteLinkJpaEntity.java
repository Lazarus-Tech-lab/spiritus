package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #30: ссылка-приглашение. */
@Entity
@Table(name = "invite_links")
public class InviteLinkJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(nullable = false, unique = true, length = 64)
    private String token;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "usage_limit")
    private Integer usageLimit;

    @Column(name = "usage_count", nullable = false)
    private int usageCount;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected InviteLinkJpaEntity() {}

    public InviteLinkJpaEntity(UUID id, UUID chatId, String token, UUID createdBy, Instant expiresAt,
                               Integer usageLimit, int usageCount, Instant revokedAt, Instant createdAt) {
        this.id = id; this.chatId = chatId; this.token = token; this.createdBy = createdBy;
        this.expiresAt = expiresAt; this.usageLimit = usageLimit; this.usageCount = usageCount;
        this.revokedAt = revokedAt; this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public String getToken() { return token; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getExpiresAt() { return expiresAt; }
    public Integer getUsageLimit() { return usageLimit; }
    public int getUsageCount() { return usageCount; }
    public Instant getRevokedAt() { return revokedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
