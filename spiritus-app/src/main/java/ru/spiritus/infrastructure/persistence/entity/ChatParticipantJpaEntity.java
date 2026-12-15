package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_participants", uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"chat_id", "user_id"}))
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

    @Column(name = "chat_folder_id")
    private UUID chatFolderId;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @Column(name = "last_read_at")
    private Instant lastReadAt;

    protected ChatParticipantJpaEntity() {}

    public ChatParticipantJpaEntity(UUID id, UUID chatId, UUID userId, ParticipantRole role, UUID chatFolderId, Instant joinedAt, Instant lastReadAt) {
        this.id = id; this.chatId = chatId; this.userId = userId;
        this.role = role; this.chatFolderId = chatFolderId; this.joinedAt = joinedAt; this.lastReadAt = lastReadAt;
    }
    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public ParticipantRole getRole() { return role; }
    public UUID getChatFolderId() { return chatFolderId; }
    public Instant getJoinedAt() { return joinedAt; }
    public Instant getLastReadAt() { return lastReadAt; }
}
