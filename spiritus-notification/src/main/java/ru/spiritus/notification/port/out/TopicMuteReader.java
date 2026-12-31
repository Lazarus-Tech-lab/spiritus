package ru.spiritus.notification.port.out;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** #621: mute темы форума. */
public interface TopicMuteReader {
    /**
     * userId → mutedUntil (только действующие) для темы, в которой лежит сообщение. Сообщение без темы относится к
     * General чата. Только для чатов с включённым форумом (is_forum): у не-форума результат пуст, даже если mute остались.
     */
    Map<UUID, Instant> mutedUntilByUserId(UUID messageId, UUID chatId);
}
