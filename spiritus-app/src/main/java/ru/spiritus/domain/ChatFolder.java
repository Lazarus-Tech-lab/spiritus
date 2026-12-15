package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** ChatFolder: серверная папка чатов пользователя (максимум 10). Без Spring/JPA. */
public class ChatFolder {
    private UUID id;
    private UUID userId;
    private String title;
    private String color;
    private Integer sortOrder;
    private Instant createdAt;
    private Instant updatedAt;

    public ChatFolder(UUID id, UUID userId, String title, String color, Integer sortOrder, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.title = cleanTitle(title);
        this.color = color;
        this.sortOrder = sortOrder == null ? 0 : sortOrder;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static ChatFolder create(UUID userId, String title, String color, Integer sortOrder) {
        Instant now = Instant.now();
        return new ChatFolder(UUID.randomUUID(), userId, title, color, sortOrder, now, now);
    }

    public void update(String title, String color, Integer sortOrder) {
        if (title != null) this.title = cleanTitle(title);
        if (color != null) this.color = color;
        if (sortOrder != null) this.sortOrder = sortOrder;
        this.updatedAt = Instant.now();
    }

    static String cleanTitle(String title) {
        String trimmed = User.requireNonBlank(title, "title");
        if (trimmed.length() > 64) {
            throw new IllegalArgumentException("title must be at most 64 characters");
        }
        return trimmed;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getTitle() { return title; }
    public String getColor() { return color; }
    public Integer getSortOrder() { return sortOrder; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
