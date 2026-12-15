package ru.spiritus.notification.web.dto;

import ru.spiritus.notification.domain.Notification;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** dto_notification_response: payload SSE-события notification.created. */
public record NotificationResponse(
        UUID id,
        UUID recipientId,
        UUID chatId,
        UUID messageId,
        String type,
        @JsonProperty("isRead") boolean read,
        Instant createdAt,
        boolean mentioned) {

    public static NotificationResponse from(Notification n) {
        return from(n, false);
    }

    /** #25: mentioned — получатель упомянут в этом сообщении (@ник). */
    public static NotificationResponse from(Notification n, boolean mentioned) {
        return new NotificationResponse(n.getId(), n.getRecipientId(), n.getChatId(), n.getMessageId(),
                n.getType(), n.isRead(), n.getCreatedAt(), mentioned);
    }
}
