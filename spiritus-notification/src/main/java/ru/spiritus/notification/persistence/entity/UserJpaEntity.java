package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Минимальный маппинг users для записи last_seen_at при отключении SSE. */
@Entity
@Table(name = "users")
public class UserJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    protected UserJpaEntity() {}

    public UUID getId() { return id; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
}
