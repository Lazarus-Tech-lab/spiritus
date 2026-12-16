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

    // #7/#85: настройки чата на пользователя.
    @Column(name = "muted_until")
    private Instant mutedUntil;

    @Column(name = "pinned_at")
    private Instant pinnedAt;

    @Column(name = "notify_preview", nullable = false)
    private boolean notifyPreview = true;

    @Column(name = "notify_sound", nullable = false)
    private boolean notifySound = true;

    @Column(name = "notify_vibrate", nullable = false)
    private boolean notifyVibrate = true;

    protected ChatParticipantJpaEntity() {}

    public ChatParticipantJpaEntity(UUID id, UUID chatId, UUID userId, ParticipantRole role, UUID chatFolderId, Instant joinedAt, Instant lastReadAt) {
        this(id, chatId, userId, role, chatFolderId, joinedAt, lastReadAt, null, null, true, true, true);
    }

    public ChatParticipantJpaEntity(UUID id, UUID chatId, UUID userId, ParticipantRole role, UUID chatFolderId, Instant joinedAt, Instant lastReadAt,
                                    Instant mutedUntil, Instant pinnedAt, boolean notifyPreview, boolean notifySound, boolean notifyVibrate) {
        this.id = id; this.chatId = chatId; this.userId = userId;
        this.role = role; this.chatFolderId = chatFolderId; this.joinedAt = joinedAt; this.lastReadAt = lastReadAt;
        this.mutedUntil = mutedUntil; this.pinnedAt = pinnedAt;
        this.notifyPreview = notifyPreview; this.notifySound = notifySound; this.notifyVibrate = notifyVibrate;
    }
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
