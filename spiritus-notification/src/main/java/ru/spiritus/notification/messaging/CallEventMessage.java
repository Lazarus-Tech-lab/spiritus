package ru.spiritus.notification.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Событие звонка 1:1 (#465) из RabbitMQ: ключ {@code call.<type>}. Формат совпадает с
 * {@code ru.spiritus.application.port.out.CallEvent} основного приложения. {@code targets} — адресаты, вычисленные app:
 * sessionId=null — все устройства пользователя, иначе только эта сессия. В SSE уходит без {@code targets}.
 */
public record CallEventMessage(String type, UUID callId, UUID chatId, UUID actorId, UUID fromUserId,
                               String state, String reason, boolean video, UUID acceptedSessionId,
                               String kind, String sdp, String candidate, String sdpMid, Integer sdpMLineIndex,
                               Instant at, List<Target> targets) {
    public record Target(UUID userId, UUID sessionId) {}

    public static final String INCOMING = "call.incoming";
    public static final String ACCEPTED = "call.accepted";
    public static final String ENDED = "call.ended";
    public static final String SIGNAL = "call.signal";

    public CallEventMessage withoutTargets() {
        return new CallEventMessage(type, callId, chatId, actorId, fromUserId, state, reason, video, acceptedSessionId,
                kind, sdp, candidate, sdpMid, sdpMLineIndex, at, null);
    }
}
