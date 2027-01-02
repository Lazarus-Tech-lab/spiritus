package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** #752: ограничение участника; PK (chat_id, user_id). */
@Entity
@Table(name = "chat_restrictions")
@IdClass(ChatRestrictionJpaEntity.Key.class)
public class ChatRestrictionJpaEntity {
    public static class Key implements Serializable {
        private UUID chatId;
        private UUID userId;
        public Key() {}
        public Key(UUID chatId, UUID userId) { this.chatId = chatId; this.userId = userId; }
        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(chatId, k.chatId) && Objects.equals(userId, k.userId);
        }
        @Override public int hashCode() { return Objects.hash(chatId, userId); }
    }

    @Id
    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "can_send_messages", nullable = false)
    private boolean canSendMessages;

    @Column(name = "can_send_media", nullable = false)
    private boolean canSendMedia;

    @Column(name = "can_send_polls", nullable = false)
    private boolean canSendPolls;

    @Column(name = "can_send_other", nullable = false)
    private boolean canSendOther;

    @Column(name = "restricted_by", nullable = false)
    private UUID restrictedBy;

    @Column(name = "until_date")
    private Instant untilDate;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ChatRestrictionJpaEntity() {}

    public ChatRestrictionJpaEntity(UUID chatId, UUID userId, boolean canSendMessages, boolean canSendMedia,
                                    boolean canSendPolls, boolean canSendOther, UUID restrictedBy,
                                    Instant untilDate, Instant createdAt) {
        this.chatId = chatId; this.userId = userId;
        this.canSendMessages = canSendMessages; this.canSendMedia = canSendMedia;
        this.canSendPolls = canSendPolls; this.canSendOther = canSendOther;
        this.restrictedBy = restrictedBy; this.untilDate = untilDate; this.createdAt = createdAt;
    }

    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public boolean isCanSendMessages() { return canSendMessages; }
    public boolean isCanSendMedia() { return canSendMedia; }
    public boolean isCanSendPolls() { return canSendPolls; }
    public boolean isCanSendOther() { return canSendOther; }
    public UUID getRestrictedBy() { return restrictedBy; }
    public Instant getUntilDate() { return untilDate; }
    public Instant getCreatedAt() { return createdAt; }
}
