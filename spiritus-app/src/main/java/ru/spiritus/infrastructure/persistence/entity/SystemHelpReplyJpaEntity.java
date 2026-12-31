package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "system_help_replies")
public class SystemHelpReplyJpaEntity {
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "last_sent_at", nullable = false)
    private Instant lastSentAt;

    protected SystemHelpReplyJpaEntity() {}

    public SystemHelpReplyJpaEntity(UUID userId, Instant lastSentAt) {
        this.userId = userId; this.lastSentAt = lastSentAt;
    }
}
