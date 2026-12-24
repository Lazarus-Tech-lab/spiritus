package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Событие звонка (#465): уходит в RabbitMQ с ключом {@code call.<type>}, spiritus-notification рассылает его по SSE
 * под именем {@code type}. {@code targets} — адресаты, вычисленные app (sessionId=null — все устройства пользователя).
 */
public record CallEvent(String type, UUID callId, UUID chatId, UUID actorId, UUID fromUserId,
                        String state, String reason, boolean video, UUID acceptedSessionId,
                        String kind, String sdp, String candidate, String sdpMid, Integer sdpMLineIndex,
                        Instant at, List<Target> targets) {
    public record Target(UUID userId, UUID sessionId) {}

    public static final String INCOMING = "call.incoming";
    public static final String ACCEPTED = "call.accepted";
    public static final String ENDED = "call.ended";
    public static final String SIGNAL = "call.signal";
}
