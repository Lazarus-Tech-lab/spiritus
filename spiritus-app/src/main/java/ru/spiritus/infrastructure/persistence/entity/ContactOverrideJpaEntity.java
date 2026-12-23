package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #333: contact_overrides. */
@Entity
@Table(name = "contact_overrides")
public class ContactOverrideJpaEntity {
    @Id @Column(nullable = false) private UUID id;
    @Column(name = "owner_id", nullable = false) private UUID ownerId;
    @Column(name = "target_id", nullable = false) private UUID targetId;
    @Column(name = "display_name", length = 128) private String displayName;
    @Column(name = "avatar_storage_key", columnDefinition = "TEXT") private String avatarStorageKey;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected ContactOverrideJpaEntity() {}

    public ContactOverrideJpaEntity(UUID id, UUID ownerId, UUID targetId, String displayName, String avatarStorageKey, Instant updatedAt) {
        this.id = id; this.ownerId = ownerId; this.targetId = targetId;
        this.displayName = displayName; this.avatarStorageKey = avatarStorageKey; this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public UUID getTargetId() { return targetId; }
    public String getDisplayName() { return displayName; }
    public String getAvatarStorageKey() { return avatarStorageKey; }
    public Instant getUpdatedAt() { return updatedAt; }
}
