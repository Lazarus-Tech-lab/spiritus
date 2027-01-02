package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatRestriction;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #752: ограничения участников чата (одна строка на пару чат+пользователь). */
public interface ChatRestrictionRepository {
    ChatRestriction save(ChatRestriction restriction);
    Optional<ChatRestriction> find(UUID chatId, UUID userId);
    void delete(UUID chatId, UUID userId);
    /** Пачкой для списка чатов: все записи (в т.ч. истёкшие — фильтрует вызывающий). */
    List<ChatRestriction> findByChatIds(Collection<UUID> chatIds);
}
