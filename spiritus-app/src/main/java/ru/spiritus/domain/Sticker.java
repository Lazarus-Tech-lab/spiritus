package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public class Sticker {
    private UUID id;
    private UUID packId;
    private String storageKey;
    private String contentType;
    private long sizeBytes;
    private Integer width;
    private Integer height;
    private String emoji;
    private Integer sortOrder;
    private Instant createdAt;
    private Instant deletedAt;

    public Sticker(UUID id, UUID packId, String storageKey, String contentType, long sizeBytes,
                   Integer width, Integer height, String emoji, Integer sortOrder, Instant createdAt, Instant deletedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.packId = Objects.requireNonNull(packId, "packId");
        this.storageKey = User.requireNonBlank(storageKey, "storageKey");
        this.contentType = User.requireNonBlank(contentType, "contentType");
        this.sizeBytes = sizeBytes;
        this.width = width;
        this.height = height;
        this.emoji = emoji;
        this.sortOrder = sortOrder == null ? 0 : sortOrder;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.deletedAt = deletedAt;
    }

    public static Sticker create(UUID packId, String storageKey, String contentType, long sizeBytes,
                                 Integer width, Integer height, String emoji, Integer sortOrder) {
        return new Sticker(UUID.randomUUID(), packId, storageKey, contentType, sizeBytes,
                width, height, emoji, sortOrder, Instant.now(), null);
    }

    public void softDelete(Instant now) {
        if (this.deletedAt == null) this.deletedAt = Objects.requireNonNull(now, "now");
    }

    public boolean isDeleted() { return deletedAt != null; }

    public UUID getId() { return id; }
    public UUID getPackId() { return packId; }
    public String getStorageKey() { return storageKey; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public Integer getWidth() { return width; }
    public Integer getHeight() { return height; }
    public String getEmoji() { return emoji; }
    public Integer getSortOrder() { return sortOrder; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeletedAt() { return deletedAt; }
}
