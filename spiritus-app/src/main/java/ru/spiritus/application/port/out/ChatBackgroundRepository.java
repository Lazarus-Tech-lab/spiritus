package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatBackground;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #318: фоны чатов пользователя (chatId null — общий). */
public interface ChatBackgroundRepository {
    List<ChatBackground> findByUser(UUID userId);
    Optional<ChatBackground> find(UUID userId, UUID chatId);
    ChatBackground save(ChatBackground background);
    void delete(UUID userId, UUID chatId);
}
