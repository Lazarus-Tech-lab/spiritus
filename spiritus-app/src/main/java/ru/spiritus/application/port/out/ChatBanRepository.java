package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatBan;

import java.util.Optional;
import java.util.UUID;

/** #748: баны участников чата (одна строка на пару чат+пользователь). */
public interface ChatBanRepository {
    /** Создаёт или обновляет бан (повторный бан меняет срок). */
    ChatBan save(ChatBan ban);
    Optional<ChatBan> find(UUID chatId, UUID userId);
    void delete(UUID chatId, UUID userId);
    void deleteByChatId(UUID chatId);
}
