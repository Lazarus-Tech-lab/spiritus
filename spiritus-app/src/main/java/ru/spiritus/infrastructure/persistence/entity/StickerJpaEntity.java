package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stickers")
public class StickerJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "pack_id", nullable = false)
    private UUID packId;

    @Column(name = "storage_key", nullable = false, columnDefinition = "TEXT")
    private String storageKey;

    @Column(name = "content_type", nullable = false, length = 128)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(nullable = false)
    private Integer width;

    @Column(nullable = false)
    private Integer height;

    @Column(length = 32)
    private String emoji;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(length = 32)
    private String name;

    @jakarta.persistence.Convert(converter = StringListJsonConverter.class)
    @Column(length = 1024)
    private java.util.List<String> emojis;

    @jakarta.persistence.Convert(converter = StringListJsonConverter.class)
    @Column(length = 1024)
    private java.util.List<String> keywords;

    /** #511: ревизия файла (после починки анимации = 1). */
    @Column(nullable = false, columnDefinition = "integer default 0")
    private int rev;

    protected StickerJpaEntity() {}

    public StickerJpaEntity withRev(int rev) { this.rev = rev; return this; }
    public int getRev() { return rev; }

    public StickerJpaEntity withMeta(String name, java.util.List<String> emojis, java.util.List<String> keywords) {
        this.name = name; this.emojis = emojis; this.keywords = keywords;
        return this;
    }
    public String getName() { return name; }
    public java.util.List<String> getEmojis() { return emojis; }
    public java.util.List<String> getKeywords() { return keywords; }

    public StickerJpaEntity(UUID id, UUID packId, String storageKey, String contentType, long sizeBytes,
                            Integer width, Integer height, String emoji, Integer sortOrder, Instant createdAt, Instant deletedAt) {
        this.id = id; this.packId = packId; this.storageKey = storageKey; this.contentType = contentType;
        this.sizeBytes = sizeBytes; this.width = width; this.height = height; this.emoji = emoji;
        this.sortOrder = sortOrder; this.createdAt = createdAt; this.deletedAt = deletedAt;
    }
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
