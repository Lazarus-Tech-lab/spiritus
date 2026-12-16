package ru.spiritus.notification.port.out;

import java.util.List;
import java.util.UUID;

/** Участники чата = получатели уведомлений (чтение chat_participants). */
public interface ChatParticipantReader {
    List<UUID> findUserIdsByChatId(UUID chatId);

    /** Все пользователи, состоящие с данным в общих чатах, включая самого пользователя (#48, user.updated). */
    List<UUID> findCoParticipantUserIds(UUID userId);

    /** #7/#85: userId → mutedUntil для участников чата (mute подавляет системные уведомления). */
    java.util.Map<UUID, java.time.Instant> mutedUntilByUserId(UUID chatId);
}
