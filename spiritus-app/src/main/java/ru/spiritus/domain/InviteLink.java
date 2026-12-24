package ru.spiritus.domain;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/** #30: ссылка-приглашение в группу/канал; срок и лимит необязательны, отзывается владельцем. */
public class InviteLink {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UUID id;
    private final UUID chatId;
    private final String token;
    private final UUID createdBy;
    private final Instant expiresAt;
    private final Integer usageLimit;
    private final int usageCount;
    private final Instant revokedAt;
    private final Instant createdAt;

    public InviteLink(UUID id, UUID chatId, String token, UUID createdBy, Instant expiresAt, Integer usageLimit,
                      int usageCount, Instant revokedAt, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.token = Objects.requireNonNull(token, "token");
        this.createdBy = createdBy;
        this.expiresAt = expiresAt;
        this.usageLimit = usageLimit;
        this.usageCount = usageCount;
        this.revokedAt = revokedAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static InviteLink create(UUID chatId, UUID createdBy, Instant expiresAt, Integer usageLimit, Instant now) {
        if (usageLimit != null && usageLimit < 1) throw new IllegalArgumentException("usageLimit must be >= 1");
        if (expiresAt != null && !expiresAt.isAfter(now)) throw new IllegalArgumentException("expiresAt must be in the future");
        return new InviteLink(UUID.randomUUID(), chatId, newToken(), createdBy, expiresAt, usageLimit, 0, null, now);
    }

    /** 16 байт SecureRandom, base64url без заполнения. */
    public static String newToken() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public boolean isRevoked() { return revokedAt != null; }
    public boolean isExpired(Instant now) { return expiresAt != null && !expiresAt.isAfter(now); }
    public boolean isExhausted() { return usageLimit != null && usageCount >= usageLimit; }
    public boolean isActive(Instant now) { return !isRevoked() && !isExpired(now) && !isExhausted(); }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public String getToken() { return token; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getExpiresAt() { return expiresAt; }
    public Integer getUsageLimit() { return usageLimit; }
    public int getUsageCount() { return usageCount; }
    public Instant getRevokedAt() { return revokedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
