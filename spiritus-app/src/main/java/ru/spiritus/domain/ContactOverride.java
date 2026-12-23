package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #333: своё имя и/или фото пользователя [targetId], которое видит только [ownerId]. */
public record ContactOverride(UUID id, UUID ownerId, UUID targetId, String displayName, String avatarStorageKey, Instant updatedAt) {
    public static final int MAX_NAME = 128;

    public boolean isEmpty() { return displayName == null && avatarStorageKey == null; }
}
