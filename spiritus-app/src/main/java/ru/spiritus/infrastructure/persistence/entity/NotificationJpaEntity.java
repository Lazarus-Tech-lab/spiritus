package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Минимальный маппинг notifications в app: нужен только для cleanup истекших SECRET-сообщений. */
@Entity
@Table(name = "notifications")
public class NotificationJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "message_id")
    private UUID messageId;

    protected NotificationJpaEntity() {}

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
}
