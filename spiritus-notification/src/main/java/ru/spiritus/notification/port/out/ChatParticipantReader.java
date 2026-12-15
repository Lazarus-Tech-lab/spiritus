package ru.spiritus.notification.port.out;

import java.util.List;
import java.util.UUID;

/** Участники чата = получатели уведомлений (чтение chat_participants). */
public interface ChatParticipantReader {
    List<UUID> findUserIdsByChatId(UUID chatId);
}
