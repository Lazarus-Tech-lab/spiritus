package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #26 (B13): отложенное текстовое сообщение. Переходы: PENDING → SENDING → SENT | FAILED; PENDING → CANCELLED. */
public class ScheduledMessage {
    public enum Status { PENDING, SENDING, SENT, CANCELLED, FAILED }

    private final UUID id;
    private final UUID chatId;
    private final UUID authorId;
    private String body;
    private final UUID replyToMessageId;
    private final UUID topicId;
    private Instant sendAt;
    private Status status;
    private UUID messageId;
    private String error;
    private final Instant createdAt;
    private Instant updatedAt;

    public ScheduledMessage(UUID id, UUID chatId, UUID authorId, String body, UUID replyToMessageId, UUID topicId,
                            Instant sendAt, Status status, UUID messageId, String error, Instant createdAt,
                            Instant updatedAt) {
        this.id = id; this.chatId = chatId; this.authorId = authorId; this.body = body;
        this.replyToMessageId = replyToMessageId; this.topicId = topicId; this.sendAt = sendAt; this.status = status;
        this.messageId = messageId; this.error = error; this.createdAt = createdAt; this.updatedAt = updatedAt;
    }

    public static ScheduledMessage create(UUID chatId, UUID authorId, String body, UUID replyToMessageId,
                                          UUID topicId, Instant sendAt, Instant now) {
        return new ScheduledMessage(UUID.randomUUID(), chatId, authorId, body, replyToMessageId, topicId, sendAt,
                Status.PENDING, null, null, now, now);
    }

    /** Менять и отменять можно только ещё не взятое планировщиком. */
    public boolean isEditable() { return status == Status.PENDING; }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getAuthorId() { return authorId; }
    public String getBody() { return body; }
    public UUID getReplyToMessageId() { return replyToMessageId; }
    public UUID getTopicId() { return topicId; }
    public Instant getSendAt() { return sendAt; }
    public Status getStatus() { return status; }
    public UUID getMessageId() { return messageId; }
    public String getError() { return error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
