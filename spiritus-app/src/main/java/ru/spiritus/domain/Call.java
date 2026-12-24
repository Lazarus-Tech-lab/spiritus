package ru.spiritus.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: звонок 1:1 в DIRECT-чате (#465). Переходы состояния делает репозиторий условным UPDATE (гонки), не сеттерами. */
public class Call {
    private final UUID id;
    private final UUID chatId;
    private final UUID callerId;
    private final UUID calleeId;
    private final UUID callerSessionId;
    private final UUID calleeSessionId;
    private final CallState state;
    private final CallEndReason reason;
    private final boolean video;
    private final boolean videoUsed;
    private final Instant createdAt;
    private final Instant answeredAt;
    private final Instant endedAt;
    private final UUID messageId;

    public Call(UUID id, UUID chatId, UUID callerId, UUID calleeId, UUID callerSessionId, UUID calleeSessionId,
                CallState state, CallEndReason reason, boolean video, boolean videoUsed,
                Instant createdAt, Instant answeredAt, Instant endedAt, UUID messageId) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.callerId = Objects.requireNonNull(callerId, "callerId");
        this.calleeId = Objects.requireNonNull(calleeId, "calleeId");
        this.callerSessionId = Objects.requireNonNull(callerSessionId, "callerSessionId");
        this.calleeSessionId = calleeSessionId;
        this.state = Objects.requireNonNull(state, "state");
        this.reason = reason;
        this.video = video;
        this.videoUsed = videoUsed;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.answeredAt = answeredAt;
        this.endedAt = endedAt;
        this.messageId = messageId;
    }

    public static Call ringing(UUID chatId, UUID callerId, UUID calleeId, UUID callerSessionId, boolean video, Instant now) {
        return new Call(UUID.randomUUID(), chatId, callerId, calleeId, callerSessionId, null,
                CallState.RINGING, null, video, false, now, null, null, null);
    }

    /** Сразу завершённый звонок: собеседник занят. */
    public static Call busy(UUID chatId, UUID callerId, UUID calleeId, UUID callerSessionId, boolean video, Instant now) {
        return new Call(UUID.randomUUID(), chatId, callerId, calleeId, callerSessionId, null,
                CallState.ENDED, CallEndReason.BUSY, video, false, now, null, now, null);
    }

    public boolean isParticipant(UUID userId) { return callerId.equals(userId) || calleeId.equals(userId); }
    public UUID peerOf(UUID userId) { return callerId.equals(userId) ? calleeId : callerId; }
    public boolean isEnded() { return state == CallState.ENDED; }

    /** Длительность разговора, с (от ответа до завершения); 0 — разговора не было. */
    public long durationSec() {
        if (answeredAt == null || endedAt == null) return 0;
        return Math.max(0, Duration.between(answeredAt, endedAt).getSeconds());
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getCallerId() { return callerId; }
    public UUID getCalleeId() { return calleeId; }
    public UUID getCallerSessionId() { return callerSessionId; }
    public UUID getCalleeSessionId() { return calleeSessionId; }
    public CallState getState() { return state; }
    public CallEndReason getReason() { return reason; }
    public boolean isVideo() { return video; }
    public boolean isVideoUsed() { return videoUsed; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getAnsweredAt() { return answeredAt; }
    public Instant getEndedAt() { return endedAt; }
    public UUID getMessageId() { return messageId; }
}
