package ru.spiritus.application.port.out;

import java.util.Collection;
import java.util.UUID;

/** Инвалидация кэша списка чатов в Redis (arch_cache). */
public interface ChatCachePort {
    void invalidateChatList(UUID userId);

    default void invalidateChatLists(Collection<UUID> userIds) {
        if (userIds != null) {
            userIds.forEach(this::invalidateChatList);
        }
    }
}
