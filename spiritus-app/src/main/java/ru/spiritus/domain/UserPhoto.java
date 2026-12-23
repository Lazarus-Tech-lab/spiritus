package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * #331: фото профиля. MAIN — история основных аватарок (текущая — users.avatar_storage_key), PUBLIC — публичное
 * фото для тех, кому основное не видно (#332). id совпадает с UUID в ключе файла (avatars/{id}.{ext}).
 */
public class UserPhoto {
    public static final String MAIN = "MAIN";
    public static final String PUBLIC = "PUBLIC";

    private final UUID id;
    private final UUID userId;
    private final String kind;
    private final String storageKey;
    private Instant createdAt;

    public UserPhoto(UUID id, UUID userId, String kind, String storageKey, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.kind = kind;
        this.storageKey = storageKey;
        this.createdAt = createdAt;
    }

    /** Поднять наверх истории (снова сделать основным). */
    public void touch(Instant now) { this.createdAt = now; }

    /** id фото по ключу файла avatars/{uuid}.{ext}; null — ключ старого формата. */
    public static UUID idFromKey(String storageKey) {
        if (storageKey == null) return null;
        int slash = storageKey.lastIndexOf('/');
        int dot = storageKey.lastIndexOf('.');
        String raw = storageKey.substring(slash + 1, dot > slash ? dot : storageKey.length());
        try { return UUID.fromString(raw); } catch (IllegalArgumentException e) { return null; }
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getKind() { return kind; }
    public String getStorageKey() { return storageKey; }
    public Instant getCreatedAt() { return createdAt; }
}
