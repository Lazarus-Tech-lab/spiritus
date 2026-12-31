package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #26 (B13): scheduled_messages. */
@Entity
@Table(name = "scheduled_messages")
public class ScheduledMessageJpaEntity {
    @Id @Column(name = "id", nullable = false) private UUID id;
    @Column(name = "chat_id", nullable = false) private UUID chatId;
    @Column(name = "author_id", nullable = false) private UUID authorId;
    @Column(name = "body", nullable = false, columnDefinition = "TEXT") private String body;
    @Column(name = "reply_to_message_id") private UUID replyToMessageId;
    @Column(name = "topic_id") private UUID topicId;
    @Column(name = "send_at", nullable = false) private Instant sendAt;
    @Column(name = "status", nullable = false, length = 16) private String status;
    @Column(name = "message_id") private UUID messageId;
    @Column(name = "error", length = 255) private String error;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected ScheduledMessageJpaEntity() {}

    public ScheduledMessageJpaEntity(UUID id, UUID chatId, UUID authorId, String body, UUID replyToMessageId, UUID topicId,
                                     Instant sendAt, String status, UUID messageId, String error,
                                     Instant createdAt, Instant updatedAt) {
        this.id = id; this.chatId = chatId; this.authorId = authorId; this.body = body;
        this.replyToMessageId = replyToMessageId; this.topicId = topicId; this.sendAt = sendAt; this.status = status;
        this.messageId = messageId; this.error = error; this.createdAt = createdAt; this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getAuthorId() { return authorId; }
    public String getBody() { return body; }
    public UUID getReplyToMessageId() { return replyToMessageId; }
    public UUID getTopicId() { return topicId; }
    public Instant getSendAt() { return sendAt; }
    public String getStatus() { return status; }
    public UUID getMessageId() { return messageId; }
    public String getError() { return error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
