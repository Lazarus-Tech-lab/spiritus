package ru.spiritus.notification.port.out;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** #621: mute темы форума. */
public interface TopicMuteReader {
    /**
     * userId → mutedUntil (только действующие) для темы, в которой лежит сообщение. Сообщение без темы относится к
     * General темы чата; у чата без тем (не форум) результат пуст.
     */
    Map<UUID, Instant> mutedUntilByUserId(UUID messageId, UUID chatId);
}
