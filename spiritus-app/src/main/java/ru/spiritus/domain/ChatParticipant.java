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
    /** #7/#85: до какого момента уведомления чата выключены (null — включены). */
    private Instant mutedUntil;
    /** #7: чат закреплён у пользователя (null — нет); время закрепления для порядка. */
    private Instant pinnedAt;
    /** #85: показывать текст в уведомлениях, звук и вибрацию этого чата. */
    private boolean notifyPreview = true;
    private boolean notifySound = true;
    private boolean notifyVibrate = true;

    public ChatParticipant(UUID id, UUID chatId, UUID userId, ParticipantRole role, UUID chatFolderId, Instant joinedAt, Instant lastReadAt) {
        this(id, chatId, userId, role, chatFolderId, joinedAt, lastReadAt, null, null, true, true, true);
    }

    public ChatParticipant(UUID id, UUID chatId, UUID userId, ParticipantRole role, UUID chatFolderId, Instant joinedAt, Instant lastReadAt,
                           Instant mutedUntil, Instant pinnedAt, boolean notifyPreview, boolean notifySound, boolean notifyVibrate) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.role = Objects.requireNonNull(role, "role");
        this.chatFolderId = chatFolderId;
        this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt");
        this.lastReadAt = lastReadAt;
        this.mutedUntil = mutedUntil;
        this.pinnedAt = pinnedAt;
        this.notifyPreview = notifyPreview;
        this.notifySound = notifySound;
        this.notifyVibrate = notifyVibrate;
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

    /** #7/#85: null в любом поле — не менять; mutedUntil=null при [muteChange] сбрасывает mute. */
    public void updateNotificationSettings(Instant mutedUntil, Boolean preview, Boolean sound, Boolean vibrate, boolean muteChange) {
        if (muteChange) this.mutedUntil = mutedUntil;
        if (preview != null) this.notifyPreview = preview;
        if (sound != null) this.notifySound = sound;
        if (vibrate != null) this.notifyVibrate = vibrate;
    }

    /** #7: закрепить (время) или открепить (null). */
    public void setPinnedAt(Instant pinnedAt) {
        this.pinnedAt = pinnedAt;
    }

    public boolean isMuted(Instant now) {
        return mutedUntil != null && mutedUntil.isAfter(now);
    }

    public boolean isPinned() { return pinnedAt != null; }

    public boolean isOwner() { return role == ParticipantRole.OWNER; }
    public boolean isAdmin() { return role == ParticipantRole.ADMIN; }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public ParticipantRole getRole() { return role; }
    public UUID getChatFolderId() { return chatFolderId; }
    public Instant getJoinedAt() { return joinedAt; }
    public Instant getLastReadAt() { return lastReadAt; }
    public Instant getMutedUntil() { return mutedUntil; }
    public Instant getPinnedAt() { return pinnedAt; }
    public boolean isNotifyPreview() { return notifyPreview; }
    public boolean isNotifySound() { return notifySound; }
    public boolean isNotifyVibrate() { return notifyVibrate; }
}
