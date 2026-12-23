package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #327: polls. */
@Entity
@Table(name = "polls")
public class PollJpaEntity {
    @Id @Column(nullable = false) private UUID id;
    @Column(name = "message_id", nullable = false, unique = true) private UUID messageId;
    @Column(nullable = false, length = 16) private String kind;
    @Column(nullable = false, length = 300) private String question;
    @Column(nullable = false) private boolean multiple;
    @Column(nullable = false) private boolean anonymous;
    @Column(nullable = false) private boolean closed;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected PollJpaEntity() {}

    public PollJpaEntity(UUID id, UUID messageId, String kind, String question, boolean multiple, boolean anonymous, boolean closed, Instant createdAt) {
        this.id = id; this.messageId = messageId; this.kind = kind; this.question = question;
        this.multiple = multiple; this.anonymous = anonymous; this.closed = closed; this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public String getKind() { return kind; }
    public String getQuestion() { return question; }
    public boolean isMultiple() { return multiple; }
    public boolean isAnonymous() { return anonymous; }
    public boolean isClosed() { return closed; }
    public Instant getCreatedAt() { return createdAt; }
}
