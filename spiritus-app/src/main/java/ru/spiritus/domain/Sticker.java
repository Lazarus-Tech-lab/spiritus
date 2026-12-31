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
    private String name;
    private java.util.List<String> emojis;
    private java.util.List<String> keywords;
    private Instant createdAt;
    private Instant deletedAt;
    /** #511: ревизия файла; клиенты включают в ключ кэша. */
    private int rev;

    public Sticker withRev(int rev) { this.rev = rev; return this; }
    public int getRev() { return rev; }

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

    public Sticker(UUID id, UUID packId, String storageKey, String contentType, long sizeBytes,
                   Integer width, Integer height, String emoji, Integer sortOrder, Instant createdAt, Instant deletedAt,
                   String name, java.util.List<String> emojis, java.util.List<String> keywords) {
        this(id, packId, storageKey, contentType, sizeBytes, width, height, emoji, sortOrder, createdAt, deletedAt);
        this.name = name;
        this.emojis = emojis == null ? null : new java.util.ArrayList<>(emojis);
        this.keywords = keywords == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(keywords);
    }

    /** #457: метаданные смайлика; emoji = первый из emojis (для старых клиентов). null = не менять. */
    public void updateMeta(String name, java.util.List<String> emojis, java.util.List<String> keywords) {
        if (name != null) this.name = name;
        if (emojis != null) {
            this.emojis = new java.util.ArrayList<>(emojis);
            this.emoji = emojis.isEmpty() ? null : emojis.get(0);
        }
        if (keywords != null) this.keywords = new java.util.ArrayList<>(keywords);
    }

    public static Sticker create(UUID packId, String storageKey, String contentType, long sizeBytes,
                                 Integer width, Integer height, String emoji, Integer sortOrder) {
        return new Sticker(UUID.randomUUID(), packId, storageKey, contentType, sizeBytes,
                width, height, emoji, sortOrder, Instant.now(), null);
    }

    /** #603: замена картинки — новый ключ файла, rev+1; старый файл остаётся (снапшоты в сообщениях). */
    public void replaceContent(String storageKey, String contentType, long sizeBytes, Integer width, Integer height) {
        this.storageKey = User.requireNonBlank(storageKey, "storageKey");
        this.contentType = User.requireNonBlank(contentType, "contentType");
        this.sizeBytes = sizeBytes;
        this.width = width;
        this.height = height;
        this.rev++;
    }

    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }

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
    public String getName() { return name; }
    /** Запасной путь для старых записей: emojis пуст, а emoji задан -> [emoji]. */
    public java.util.List<String> getEmojis() {
        if (emojis != null && !emojis.isEmpty()) return java.util.List.copyOf(emojis);
        return emoji == null || emoji.isBlank() ? java.util.List.of() : java.util.List.of(emoji);
    }
    public java.util.List<String> getKeywords() { return keywords == null ? java.util.List.of() : java.util.List.copyOf(keywords); }
    public Integer getSortOrder() { return sortOrder; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeletedAt() { return deletedAt; }
}
