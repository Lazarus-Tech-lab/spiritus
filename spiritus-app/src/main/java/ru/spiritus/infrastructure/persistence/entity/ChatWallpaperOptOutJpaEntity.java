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

/** #405: chat_wallpaper_opt_outs — участник отключил фон чата у себя. */
@Entity
@Table(name = "chat_wallpaper_opt_outs")
@IdClass(ChatWallpaperOptOutJpaEntity.Key.class)
public class ChatWallpaperOptOutJpaEntity {
    @Id
    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ChatWallpaperOptOutJpaEntity() {}

    public ChatWallpaperOptOutJpaEntity(UUID chatId, UUID userId, Instant createdAt) {
        this.chatId = chatId; this.userId = userId; this.createdAt = createdAt;
    }

    public UUID getChatId() { return chatId; }
    public UUID getUserId() { return userId; }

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
}
