package ru.spiritus.notification.port.out;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Чтение упоминаний (#25): чтобы SSE-уведомление несло флаг mentioned для получателя. */
public interface MentionReader {
    boolean isMentioned(UUID messageId, UUID userId);
    /** #313: все упомянутые в сообщении — одним запросом (вместо isMentioned на каждого получателя). */
    Set<UUID> mentionedUserIds(UUID messageId);

    /** Пакетно для SSE-снапшота: id сообщений из списка, в которых упомянут пользователь. */
    Set<UUID> mentionedMessageIds(UUID userId, Collection<UUID> messageIds);
}
