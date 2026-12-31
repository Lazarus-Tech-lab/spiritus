package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** #690: бот — расширение записи users (kind=BOT). Токен хранится только хешем. Без Spring/JPA. */
public class Bot {
    private final UUID userId;
    private final UUID ownerId;
    private String tokenHash;
    private String description;
    private final Instant createdAt;
    private Instant updatedAt;
    /** #700: бот отвечает на inline-запросы «@bot запрос». */
    private boolean inlineEnabled;
    /** #700: подсказка в поле ввода при выбранном inline-боте (до 64 символов). */
    private String inlinePlaceholder;

    public Bot(UUID userId, UUID ownerId, String tokenHash, String description, Instant createdAt, Instant updatedAt) {
        this(userId, ownerId, tokenHash, description, createdAt, updatedAt, false, null);
    }

    public Bot(UUID userId, UUID ownerId, String tokenHash, String description, Instant createdAt, Instant updatedAt,
               boolean inlineEnabled, String inlinePlaceholder) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.ownerId = ownerId;
        this.tokenHash = tokenHash;
        this.description = description;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.inlineEnabled = inlineEnabled;
        this.inlinePlaceholder = inlinePlaceholder;
    }

    /** #700: включить/выключить inline-режим; placeholder — необязательная подсказка (до 64 символов). */
    public void configureInline(boolean enabled, String placeholder) {
        if (placeholder != null && placeholder.length() > 64) {
            throw new IllegalArgumentException("inline placeholder must be <= 64 characters");
        }
        this.inlineEnabled = enabled;
        this.inlinePlaceholder = placeholder == null || placeholder.isBlank() ? null : placeholder;
        this.updatedAt = Instant.now();
    }

    public boolean isInlineEnabled() { return inlineEnabled; }
    public String getInlinePlaceholder() { return inlinePlaceholder; }

    /** Бот создаётся только для пользователя kind=BOT, username которого оканчивается на «bot». */
    public static Bot create(User botUser, UUID ownerId, String tokenHash, String description) {
        Objects.requireNonNull(botUser, "botUser");
        if (!botUser.isBot() || !User.endsWithBotSuffix(botUser.getUsername())) {
            throw new IllegalArgumentException("bot user must have kind BOT and username ending with \"bot\"");
        }
        Instant now = Instant.now();
        return new Bot(botUser.getId(), ownerId, tokenHash, description, now, now);
    }

    public UUID getUserId() { return userId; }
    public UUID getOwnerId() { return ownerId; }
    public String getTokenHash() { return tokenHash; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
