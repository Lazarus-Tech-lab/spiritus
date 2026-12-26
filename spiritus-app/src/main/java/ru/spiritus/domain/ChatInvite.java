package ru.spiritus.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Приглашение в канал/группу (#53). Участник добавляется только через приглашение,
 * которое приглашённый принимает или отклоняет. Роль в канале — только ADMIN или SUBSCRIBER.
 * #572: приглашение адресное — карточка в личке (messageId), срок expiresAt.
 */
public class ChatInvite {
    /** #572: срок приглашения. */
    public static final Duration TTL = Duration.ofDays(7);

    private UUID id;
    private UUID chatId;
    private UUID userId;
    private UUID invitedBy;
    private ParticipantRole role;
    private InviteStatus status;
    private Instant createdAt;
    private Instant updatedAt;
    private UUID messageId;
    private Instant expiresAt;

    public ChatInvite(UUID id, UUID chatId, UUID userId, UUID invitedBy, ParticipantRole role,
                      InviteStatus status, Instant createdAt, Instant updatedAt) {
        this(id, chatId, userId, invitedBy, role, status, createdAt, updatedAt, null, null);
    }

    public ChatInvite(UUID id, UUID chatId, UUID userId, UUID invitedBy, ParticipantRole role,
                      InviteStatus status, Instant createdAt, Instant updatedAt, UUID messageId, Instant expiresAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.invitedBy = Objects.requireNonNull(invitedBy, "invitedBy");
        this.role = Objects.requireNonNull(role, "role");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.messageId = messageId;
        this.expiresAt = expiresAt;
    }

    public static ChatInvite create(UUID chatId, UUID userId, UUID invitedBy, ParticipantRole role) {
        Instant now = Instant.now();
        return new ChatInvite(UUID.randomUUID(), chatId, userId, invitedBy, role, InviteStatus.PENDING, now, now,
                null, now.plus(TTL));
    }

    /** Повторное приглашение: обновляет роль, пригласившего и срок, сбрасывает статус в PENDING. */
    public void refresh(ParticipantRole newRole) {
        refresh(newRole, invitedBy);
    }

    public void refresh(ParticipantRole newRole, UUID newInvitedBy) {
        this.role = Objects.requireNonNull(newRole, "newRole");
        this.invitedBy = Objects.requireNonNull(newInvitedBy, "newInvitedBy");
        this.status = InviteStatus.PENDING;
        this.updatedAt = Instant.now();
        this.expiresAt = updatedAt.plus(TTL);
    }

    /** #572: привязать к сообщению-карточке (повторное приглашение переносит привязку на новое сообщение). */
    public void attachMessage(UUID messageId) {
        this.messageId = messageId;
    }

    public void accept() {
        this.status = InviteStatus.ACCEPTED;
        this.updatedAt = Instant.now();
    }

    public void reject() {
        this.status = InviteStatus.REJECTED;
        this.updatedAt = Instant.now();
    }

    /** #572: просрочено — ещё не принято/не отклонено, но срок вышел. */
    public boolean isExpired(Instant now) {
        return status.isPending() && expiresAt != null && now.isAfter(expiresAt);
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public UUID getInvitedBy() { return invitedBy; }
    public ParticipantRole getRole() { return role; }
    public InviteStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public UUID getMessageId() { return messageId; }
    public Instant getExpiresAt() { return expiresAt; }
}
