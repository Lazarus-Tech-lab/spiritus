package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/** Отметка прочтения комментариев к посту (#83): таблица post_comment_reads (V12). */
@Entity
@Table(name = "post_comment_reads", uniqueConstraints = @UniqueConstraint(columnNames = {"post_id", "user_id"}))
public class PostCommentReadJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "post_id", nullable = false)
    private UUID postId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "read_at", nullable = false)
    private Instant readAt;

    protected PostCommentReadJpaEntity() {}

    public PostCommentReadJpaEntity(UUID id, UUID postId, UUID userId, Instant readAt) {
        this.id = id; this.postId = postId; this.userId = userId; this.readAt = readAt;
    }

    public UUID getId() { return id; }
    public UUID getPostId() { return postId; }
    public UUID getUserId() { return userId; }
    public Instant getReadAt() { return readAt; }
}