package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #332: privacy_exceptions. */
@Entity
@Table(name = "privacy_exceptions")
public class PrivacyExceptionJpaEntity {
    @Id @Column(nullable = false) private UUID id;
    @Column(name = "owner_id", nullable = false) private UUID ownerId;
    @Column(nullable = false, length = 16) private String setting;
    @Column(nullable = false, length = 8) private String mode;
    @Column(name = "target_user_id") private UUID targetUserId;
    @Column(name = "target_chat_id") private UUID targetChatId;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected PrivacyExceptionJpaEntity() {}

    public PrivacyExceptionJpaEntity(UUID id, UUID ownerId, String setting, String mode, UUID targetUserId, UUID targetChatId, Instant createdAt) {
        this.id = id; this.ownerId = ownerId; this.setting = setting; this.mode = mode;
        this.targetUserId = targetUserId; this.targetChatId = targetChatId; this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public String getSetting() { return setting; }
    public String getMode() { return mode; }
    public UUID getTargetUserId() { return targetUserId; }
    public UUID getTargetChatId() { return targetChatId; }
    public Instant getCreatedAt() { return createdAt; }
}
