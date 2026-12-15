package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** UserSession: сессия устройства (refresh-токен хранится только хешем). Без Spring/JPA. */
public class UserSession {
    private UUID id;
    private UUID userId;
    private String deviceName;
    private String userAgent;
    private String ipAddress;
    private String refreshTokenHash;
    private Instant lastActivityAt;
    private Instant expiresAt;
    private Instant revokedAt;
    private Instant createdAt;

    public UserSession(UUID id, UUID userId, String deviceName, String userAgent, String ipAddress,
                       String refreshTokenHash, Instant lastActivityAt, Instant expiresAt, Instant revokedAt, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.deviceName = deviceName;
        this.userAgent = userAgent;
        this.ipAddress = ipAddress;
        this.refreshTokenHash = User.requireNonBlank(refreshTokenHash, "refreshTokenHash");
        this.lastActivityAt = Objects.requireNonNull(lastActivityAt, "lastActivityAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        this.revokedAt = revokedAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static UserSession create(UUID userId, String deviceName, String userAgent, String ipAddress,
                                     String refreshTokenHash, Instant expiresAt) {
        Instant now = Instant.now();
        return new UserSession(UUID.randomUUID(), userId, deviceName, userAgent, ipAddress,
                refreshTokenHash, now, expiresAt, null, now);
    }

    public void rotate(String newRefreshTokenHash, Instant now) {
        this.refreshTokenHash = User.requireNonBlank(newRefreshTokenHash, "refreshTokenHash");
        this.lastActivityAt = Objects.requireNonNull(now, "now");
    }

    public void revoke(Instant now) {
        if (this.revokedAt == null) {
            this.revokedAt = Objects.requireNonNull(now, "now");
        }
    }

    public boolean isRevoked() { return revokedAt != null; }
    public boolean isExpired(Instant now) { return expiresAt.isBefore(now); }
    public boolean isActive(Instant now) { return revokedAt == null && !isExpired(now); }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getDeviceName() { return deviceName; }
    public String getUserAgent() { return userAgent; }
    public String getIpAddress() { return ipAddress; }
    public String getRefreshTokenHash() { return refreshTokenHash; }
    public Instant getLastActivityAt() { return lastActivityAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
