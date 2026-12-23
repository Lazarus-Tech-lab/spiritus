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

/** #351: voice_listens (ключ — вложение + пользователь). */
@Entity
@Table(name = "voice_listens")
@IdClass(VoiceListenJpaEntity.Key.class)
public class VoiceListenJpaEntity {
    @Id @Column(name = "attachment_id", nullable = false) private UUID attachmentId;
    @Id @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(name = "listened_at", nullable = false) private Instant listenedAt;

    protected VoiceListenJpaEntity() {}

    public VoiceListenJpaEntity(UUID attachmentId, UUID userId, Instant listenedAt) {
        this.attachmentId = attachmentId; this.userId = userId; this.listenedAt = listenedAt;
    }

    public UUID getAttachmentId() { return attachmentId; }
    public UUID getUserId() { return userId; }

    public static class Key implements Serializable {
        private UUID attachmentId;
        private UUID userId;
        public Key() {}
        public Key(UUID attachmentId, UUID userId) { this.attachmentId = attachmentId; this.userId = userId; }
        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(attachmentId, k.attachmentId) && Objects.equals(userId, k.userId);
        }
        @Override public int hashCode() { return Objects.hash(attachmentId, userId); }
    }
}
