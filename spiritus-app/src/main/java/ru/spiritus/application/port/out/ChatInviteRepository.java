package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatInvite;

import java.util.Optional;
import java.util.UUID;

/** #53: приглашения в группы/каналы (одна строка на пару чат+пользователь). */
public interface ChatInviteRepository {
    ChatInvite save(ChatInvite invite);
    Optional<ChatInvite> findByChatIdAndUserId(UUID chatId, UUID userId);
    /** #572: приглашения, привязанные к сообщениям-карточкам (батч для ленты). */
    java.util.List<ChatInvite> findByMessageIds(java.util.Collection<UUID> messageIds);
    /** Удаление приглашений вместе с чатом (FK chat_invites.chat_id). */
    void deleteByChatId(UUID chatId);
}
