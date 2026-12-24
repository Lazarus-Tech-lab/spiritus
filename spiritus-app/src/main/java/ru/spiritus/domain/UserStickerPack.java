package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public class UserStickerPack {
    private UUID id;
    private UUID userId;
    private UUID packId;
    private Integer sortOrder;
    private Instant addedAt;

    public UserStickerPack(UUID id, UUID userId, UUID packId, Integer sortOrder, Instant addedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.packId = Objects.requireNonNull(packId, "packId");
        this.sortOrder = sortOrder == null ? 0 : sortOrder;
        this.addedAt = Objects.requireNonNull(addedAt, "addedAt");
    }

    public static UserStickerPack create(UUID userId, UUID packId, Integer sortOrder) {
        return new UserStickerPack(UUID.randomUUID(), userId, packId, sortOrder, Instant.now());
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getPackId() { return packId; }
    public Integer getSortOrder() { return sortOrder; }
    public Instant getAddedAt() { return addedAt; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
}
