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

/** #748: бан в чате; PK (chat_id, user_id). */
@Entity
@Table(name = "chat_bans")
@IdClass(ChatBanJpaEntity.Key.class)
public class ChatBanJpaEntity {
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

    @Column(name = "banned_by", nullable = false)
    private UUID bannedBy;

    @Column(name = "until_date")
    private Instant untilDate;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ChatBanJpaEntity() {}

    public ChatBanJpaEntity(UUID chatId, UUID userId, UUID bannedBy, Instant untilDate, Instant createdAt) {
        this.chatId = chatId; this.userId = userId; this.bannedBy = bannedBy;
        this.untilDate = untilDate; this.createdAt = createdAt;
    }

    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }
    public UUID getBannedBy() { return bannedBy; }
    public Instant getUntilDate() { return untilDate; }
    public Instant getCreatedAt() { return createdAt; }
}
