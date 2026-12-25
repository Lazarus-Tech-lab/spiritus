package ru.spiritus.web.dto;

import java.time.Instant;
import java.util.UUID;

/** DTO тем форума-группы (#424). */
public final class ChatTopicWebDtos {
    private ChatTopicWebDtos() {}

    /** PATCH /api/chats/{id}/forum. */
    public record ForumRequest(boolean enabled) {}

    /** POST /api/chats/{id}/topics: title обязателен (≤ 128); iconColor — ARGB/RGB int; iconEmoji ≤ 32. */
    public record CreateTopicRequest(String title, Integer iconColor, String iconEmoji) {}

    /** PATCH …/topics/{tid}: null-поля не меняются; iconEmoji="" очищает; closed=true закрывает тему, false открывает. */
    public record UpdateTopicRequest(String title, Integer iconColor, String iconEmoji, Boolean closed) {}

    /**
     * Тема. general=true — «General» (неудаляема, без темы в messages.topicId). lastMessage/unreadCount заполнены в списке
     * (после create/update — null/0). lastMessageAt — время последнего сообщения темы (для сортировки).
     */
    public record TopicResponse(
            UUID id,
            String title,
            Integer iconColor,
            String iconEmoji,
            boolean general,
            boolean closed,
            UUID createdBy,
            MessageWebDtos.MessageResponse lastMessage,
            long unreadCount,
            Instant lastMessageAt) {}
}
