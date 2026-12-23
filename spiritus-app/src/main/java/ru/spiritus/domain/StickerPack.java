package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public class StickerPack {
    private UUID id;
    private UUID ownerId;
    private String title;
    private String description;
    private UUID previewStickerId;
    private boolean isPublic;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
    /** #319: STICKER — стикеры, EMOJI — свои смайлики (в тексте размером с эмодзи). */
    private String kind = STICKER;
    public static final String STICKER = "STICKER";
    public static final String EMOJI = "EMOJI";

    public String getKind() { return kind; }

    public StickerPack withKind(String kind) {
        this.kind = EMOJI.equals(kind) ? EMOJI : STICKER;
        return this;
    }

    public StickerPack(UUID id, UUID ownerId, String title, String description, UUID previewStickerId,
                       boolean isPublic, Instant createdAt, Instant updatedAt, Instant deletedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.title = cleanTitle(title);
        this.description = cleanDescription(description);
        this.previewStickerId = previewStickerId;
        this.isPublic = isPublic;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.deletedAt = deletedAt;
    }

    public static StickerPack create(UUID ownerId, String title, String description, boolean isPublic) {
        Instant now = Instant.now();
        return new StickerPack(UUID.randomUUID(), ownerId, title, description, null, isPublic, now, now, null);
    }

    public void update(String title, String description, UUID previewStickerId, Boolean isPublic) {
        if (title != null) this.title = cleanTitle(title);
        if (description != null) this.description = cleanDescription(description);
        if (previewStickerId != null) this.previewStickerId = previewStickerId;
        if (isPublic != null) this.isPublic = isPublic;
        this.updatedAt = Instant.now();
    }

    public void setPreviewStickerId(UUID previewStickerId) {
        this.previewStickerId = previewStickerId;
        this.updatedAt = Instant.now();
    }

    public void softDelete(Instant now) {
        if (this.deletedAt == null) this.deletedAt = Objects.requireNonNull(now, "now");
    }

    public boolean isDeleted() { return deletedAt != null; }

    static String cleanTitle(String title) {
        String trimmed = User.requireNonBlank(title, "title");
        if (trimmed.length() > 64) throw new IllegalArgumentException("title must be at most 64 characters");
        return trimmed;
    }

    static String cleanDescription(String description) {
        if (description == null) return null;
        String trimmed = description.trim();
        if (trimmed.length() > 512) throw new IllegalArgumentException("description must be at most 512 characters");
        return trimmed.isEmpty() ? null : trimmed;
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
