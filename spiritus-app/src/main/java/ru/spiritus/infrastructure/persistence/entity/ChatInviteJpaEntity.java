package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.domain.InviteStatus;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.UUID;

/** #53: приглашение в канал; UNIQUE (chat_id, user_id) — повторное приглашение обновляет строку. */
@Entity
@Table(name = "chat_invites", uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"chat_id", "user_id"}))
public class ChatInviteJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "invited_by", nullable = false)
    private UUID invitedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ParticipantRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private InviteStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** #572: сообщение-карточка в личке (null — старое приглашение или сообщение удалено). */
    @Column(name = "message_id")
    private UUID messageId;

    /** #572: срок приглашения. */
    @Column(name = "expires_at")
    private Instant expiresAt;

    protected ChatInviteJpaEntity() {}

    public ChatInviteJpaEntity(UUID id, UUID chatId, UUID userId, UUID invitedBy, ParticipantRole role,
                               InviteStatus status, Instant createdAt, Instant updatedAt,
                               UUID messageId, Instant expiresAt) {
        this.id = id; this.chatId = chatId; this.userId = userId; this.invitedBy = invitedBy;
        this.role = role; this.status = status; this.createdAt = createdAt; this.updatedAt = updatedAt;
        this.messageId = messageId; this.expiresAt = expiresAt;
    }

    public UUID getMessageId() { return messageId; }
    public Instant getExpiresAt() { return expiresAt; }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public UUID getInvitedBy() { return invitedBy; }
    public ParticipantRole getRole() { return role; }
    public InviteStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}