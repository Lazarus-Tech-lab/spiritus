package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.notification.domain.ParticipantRole;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_participants")
public class ChatParticipantJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ParticipantRole role;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @Column(name = "last_read_at")
    private Instant lastReadAt;

    /** #7/#85: до какого момента уведомления чата выключены (null — включены). */
    @Column(name = "muted_until")
    private Instant mutedUntil;

    protected ChatParticipantJpaEntity() {}
    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public ParticipantRole getRole() { return role; }
    public Instant getJoinedAt() { return joinedAt; }
    public Instant getLastReadAt() { return lastReadAt; }
    public Instant getMutedUntil() { return mutedUntil; }
}
