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

    public Bot(UUID userId, UUID ownerId, String tokenHash, String description, Instant createdAt, Instant updatedAt) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.ownerId = ownerId;
        this.tokenHash = tokenHash;
        this.description = description;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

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
