package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_sticker_packs", uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"user_id", "pack_id"}))
public class UserStickerPackJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "pack_id", nullable = false)
    private UUID packId;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected UserStickerPackJpaEntity() {}

    public UserStickerPackJpaEntity(UUID id, UUID userId, UUID packId, Integer sortOrder, Instant addedAt) {
        this.id = id; this.userId = userId; this.packId = packId;
        this.sortOrder = sortOrder; this.addedAt = addedAt;
    }
    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getPackId() { return packId; }
    public Integer getSortOrder() { return sortOrder; }
    public Instant getAddedAt() { return addedAt; }
}
