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

/** #424: граница прочтения темы пользователем (независима от общего lastReadAt участника). */
@Entity
@Table(name = "chat_topic_reads")
@IdClass(TopicReadJpaEntity.Key.class)
public class TopicReadJpaEntity {
    public static class Key implements Serializable {
        private UUID topicId;
        private UUID userId;
        public Key() {}
        public Key(UUID topicId, UUID userId) { this.topicId = topicId; this.userId = userId; }
        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(topicId, k.topicId) && Objects.equals(userId, k.userId);
        }
        @Override public int hashCode() { return Objects.hash(topicId, userId); }
    }

    @Id
    @Column(name = "topic_id", nullable = false)
    private UUID topicId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "last_read_at", nullable = false)
    private Instant lastReadAt;

    protected TopicReadJpaEntity() {}

    public TopicReadJpaEntity(UUID topicId, UUID userId, Instant lastReadAt) {
        this.topicId = topicId; this.userId = userId; this.lastReadAt = lastReadAt;
    }

    public UUID getTopicId() { return topicId; }
    public UUID getUserId() { return userId; }
    public Instant getLastReadAt() { return lastReadAt; }
}
