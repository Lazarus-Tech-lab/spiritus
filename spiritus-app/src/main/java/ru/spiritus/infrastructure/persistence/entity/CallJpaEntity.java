package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #465: calls. Переходы состояния — условными UPDATE в JpaCallRepository, не через merge. */
@Entity
@Table(name = "calls")
public class CallJpaEntity {
    @Id @Column(nullable = false) private UUID id;
    @Column(name = "chat_id", nullable = false) private UUID chatId;
    @Column(name = "caller_id", nullable = false) private UUID callerId;
    @Column(name = "callee_id", nullable = false) private UUID calleeId;
    @Column(name = "caller_session_id", nullable = false) private UUID callerSessionId;
    @Column(name = "callee_session_id") private UUID calleeSessionId;
    @Column(name = "status", nullable = false, length = 16) private String status;
    @Column(name = "end_reason", length = 16) private String endReason;
    @Column(name = "video", nullable = false) private boolean video;
    @Column(name = "video_used", nullable = false) private boolean videoUsed;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "answered_at") private Instant answeredAt;
    @Column(name = "ended_at") private Instant endedAt;
    @Column(name = "message_id") private UUID messageId;

    protected CallJpaEntity() {}

    public CallJpaEntity(UUID id, UUID chatId, UUID callerId, UUID calleeId, UUID callerSessionId, UUID calleeSessionId,
                         String status, String endReason, boolean video, boolean videoUsed,
                         Instant createdAt, Instant answeredAt, Instant endedAt, UUID messageId) {
        this.id = id; this.chatId = chatId; this.callerId = callerId; this.calleeId = calleeId;
        this.callerSessionId = callerSessionId; this.calleeSessionId = calleeSessionId;
        this.status = status; this.endReason = endReason; this.video = video; this.videoUsed = videoUsed;
        this.createdAt = createdAt; this.answeredAt = answeredAt; this.endedAt = endedAt; this.messageId = messageId;
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getCallerId() { return callerId; }
    public UUID getCalleeId() { return calleeId; }
    public UUID getCallerSessionId() { return callerSessionId; }
    public UUID getCalleeSessionId() { return calleeSessionId; }
    public String getStatus() { return status; }
    public String getEndReason() { return endReason; }
    public boolean isVideo() { return video; }
    public boolean isVideoUsed() { return videoUsed; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getAnsweredAt() { return answeredAt; }
    public Instant getEndedAt() { return endedAt; }
    public UUID getMessageId() { return messageId; }
}
