package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "sticker_packs")
public class StickerPackJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false, length = 64)
    private String title;

    @Column(length = 512)
    private String description;

    @Column(name = "preview_sticker_id")
    private UUID previewStickerId;

    @Column(name = "is_public", nullable = false)
    private boolean isPublic;

    /** #319: STICKER | EMOJI. */
    @Column(name = "kind", nullable = false, length = 16)
    private String kind = "STICKER";

    public String getKind() { return kind; }
    public StickerPackJpaEntity withKind(String kind) { this.kind = kind == null ? "STICKER" : kind; return this; }

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected StickerPackJpaEntity() {}

    public StickerPackJpaEntity(UUID id, UUID ownerId, String title, String description, UUID previewStickerId,
                                boolean isPublic, Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this.id = id; this.ownerId = ownerId; this.title = title; this.description = description;
        this.previewStickerId = previewStickerId; this.isPublic = isPublic;
        this.createdAt = createdAt; this.updatedAt = updatedAt; this.deletedAt = deletedAt;
    }
    public UUID getId() { return id; }
    public UUID getOwnerId() { return ownerId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public UUID getPreviewStickerId() { return previewStickerId; }
    public boolean isPublic() { return isPublic; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeletedAt() { return deletedAt; }
}
