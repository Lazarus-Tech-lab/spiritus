package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #252: сессии (таблица принадлежит spiritus-app) — только то, что нужно для проверки отзыва. */
@Entity
@Table(name = "user_sessions")
public class UserSessionJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected UserSessionJpaEntity() {}

    public UserSessionJpaEntity(UUID id, Instant expiresAt, Instant revokedAt) {
        this.id = id; this.expiresAt = expiresAt; this.revokedAt = revokedAt;
    }

    public UUID getId() { return id; }
    public boolean isActive(Instant now) { return revokedAt == null && expiresAt.isAfter(now); }
}
