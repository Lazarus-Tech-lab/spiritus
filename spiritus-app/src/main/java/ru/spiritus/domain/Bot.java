package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** #690: бот — расширение записи users (kind=BOT). Токен хранится только хешем. Без Spring/JPA. */
public class Bot {
    public static final int MAX_ABOUT = 120;
    public static final int MAX_DESCRIPTION = 512;
    public static final int MAX_INLINE_PLACEHOLDER = 64;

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
    /** #694: начало токена для показа владельцу (сам токен не хранится). */
    private String tokenPrefix;
    private String about;
    private boolean privacyMode = true;
    private boolean canJoinGroups = true;
    private Instant revokedAt;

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

    /** #694: загрузка полей @botfather из хранилища (не меняет updatedAt). */
    public Bot withBotFatherFields(String tokenPrefix, String about, boolean privacyMode, boolean canJoinGroups,
                                   Instant revokedAt) {
        this.tokenPrefix = tokenPrefix;
        this.about = about;
        this.privacyMode = privacyMode;
        this.canJoinGroups = canJoinGroups;
        this.revokedAt = revokedAt;
        return this;
    }

    /** #700: включить/выключить inline-режим; placeholder — необязательная подсказка (до 64 символов). */
    public void configureInline(boolean enabled, String placeholder) {
        if (placeholder != null && placeholder.length() > MAX_INLINE_PLACEHOLDER) {
            throw new IllegalArgumentException("inline placeholder must be <= 64 characters");
        }
        this.inlineEnabled = enabled;
        this.inlinePlaceholder = placeholder == null || placeholder.isBlank() ? null : placeholder;
        this.updatedAt = Instant.now();
    }

    /** #694: новый токен (хеш + префикс); снимает отзыв. */
    public void rotateToken(String newTokenHash, String newPrefix) {
        this.tokenHash = Objects.requireNonNull(newTokenHash, "tokenHash");
        this.tokenPrefix = newPrefix;
        this.revokedAt = null;
        this.updatedAt = Instant.now();
    }

    /** #694: отозвать токен: хеш обнуляется, старый токен больше не находится. */
    public void revoke() {
        this.tokenHash = null;
        this.tokenPrefix = null;
        this.revokedAt = Instant.now();
        this.updatedAt = this.revokedAt;
    }

    /** #694: описание и «О боте»; null — не менять, пустая строка — очистить. */
    public void updateProfile(String newDescription, String newAbout) {
        if (newDescription != null) {
            String d = newDescription.trim();
            if (d.length() > MAX_DESCRIPTION) throw new IllegalArgumentException("description too long");
            this.description = d.isEmpty() ? null : d;
        }
        if (newAbout != null) {
            String a = newAbout.trim();
            if (a.length() > MAX_ABOUT) throw new IllegalArgumentException("about too long");
            this.about = a.isEmpty() ? null : a;
        }
        this.updatedAt = Instant.now();
    }

    public void setPrivacyMode(boolean privacyMode) { this.privacyMode = privacyMode; this.updatedAt = Instant.now(); }
    public void setCanJoinGroups(boolean canJoinGroups) { this.canJoinGroups = canJoinGroups; this.updatedAt = Instant.now(); }

    public boolean isInlineEnabled() { return inlineEnabled; }
    public String getInlinePlaceholder() { return inlinePlaceholder; }
    public String getTokenPrefix() { return tokenPrefix; }
    public String getAbout() { return about; }
    public boolean isPrivacyMode() { return privacyMode; }
    public boolean isCanJoinGroups() { return canJoinGroups; }
    public Instant getRevokedAt() { return revokedAt; }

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
