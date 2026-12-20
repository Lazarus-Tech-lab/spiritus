package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Приглашение в канал (#53). Участник добавляется в канал только через приглашение,
 * которое приглашённый принимает или отклоняет. Роль — только ADMIN или SUBSCRIBER.
 */
public class ChatInvite {
    private UUID id;
    private UUID chatId;
    private UUID userId;
    private UUID invitedBy;
    private ParticipantRole role;
    private InviteStatus status;
    private Instant createdAt;
    private Instant updatedAt;

    public ChatInvite(UUID id, UUID chatId, UUID userId, UUID invitedBy, ParticipantRole role,
                      InviteStatus status, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.invitedBy = Objects.requireNonNull(invitedBy, "invitedBy");
        this.role = Objects.requireNonNull(role, "role");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static ChatInvite create(UUID chatId, UUID userId, UUID invitedBy, ParticipantRole role) {
        Instant now = Instant.now();
        return new ChatInvite(UUID.randomUUID(), chatId, userId, invitedBy, role, InviteStatus.PENDING, now, now);
    }

    /** Повторное приглашение: обновляет роль и сбрасывает статус в PENDING. */
    public void refresh(ParticipantRole newRole) {
        this.role = Objects.requireNonNull(newRole, "newRole");
        this.status = InviteStatus.PENDING;
        this.updatedAt = Instant.now();
    }

    public void accept() {
        this.status = InviteStatus.ACCEPTED;
        this.updatedAt = Instant.now();
    }

    public void reject() {
        this.status = InviteStatus.REJECTED;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public UUID getInvitedBy() { return invitedBy; }
    public ParticipantRole getRole() { return role; }
    public InviteStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}