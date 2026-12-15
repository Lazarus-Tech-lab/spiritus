package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public class ChatParticipant {
    private UUID id;
    private UUID chatId;
    private UUID userId;
    private ParticipantRole role;
    private UUID chatFolderId;
    private Instant joinedAt;
    private Instant lastReadAt;

    public ChatParticipant(UUID id, UUID chatId, UUID userId, ParticipantRole role, UUID chatFolderId, Instant joinedAt, Instant lastReadAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.role = Objects.requireNonNull(role, "role");
        this.chatFolderId = chatFolderId;
        this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt");
        this.lastReadAt = lastReadAt;
    }

    public static ChatParticipant create(UUID chatId, UUID userId, ParticipantRole role) {
        return new ChatParticipant(UUID.randomUUID(), chatId, userId, role, null, Instant.now(), null);
    }

    /** Идемпотентно: lastReadAt двигается только вперёд. */
    public void markRead(Instant upTo) {
        Objects.requireNonNull(upTo, "upTo");
        if (lastReadAt == null || upTo.isAfter(lastReadAt)) {
            this.lastReadAt = upTo;
        }
    }

    public void setRole(ParticipantRole newRole) {
        this.role = Objects.requireNonNull(newRole, "newRole");
    }

    public void setChatFolderId(UUID chatFolderId) {
        this.chatFolderId = chatFolderId;
    }

    public boolean isOwner() { return role == ParticipantRole.OWNER; }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public ParticipantRole getRole() { return role; }
    public UUID getChatFolderId() { return chatFolderId; }
    public Instant getJoinedAt() { return joinedAt; }
    public Instant getLastReadAt() { return lastReadAt; }
}
