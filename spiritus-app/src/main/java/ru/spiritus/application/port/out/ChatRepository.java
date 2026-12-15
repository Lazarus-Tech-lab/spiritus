package ru.spiritus.application.port.out;

import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: ChatRepository (arch_repo_chat) — чаты, участники, lastReadAt. */
public interface ChatRepository {
    Chat saveChat(Chat chat);
    Optional<Chat> findChatById(UUID chatId);
    List<Chat> findChatsByUserId(UUID userId, Instant cursorUpdatedAt, UUID cursorId, int limit);
    Optional<UUID> findDirectChatIdByPair(UUID userA, UUID userB);
    Optional<UUID> findSelfChatIdByUserId(UUID userId);
    Optional<UUID> findSecretChatIdByPair(UUID userA, UUID userB);
    List<ChatParticipant> findParticipants(UUID chatId);
    Optional<ChatParticipant> findParticipant(UUID chatId, UUID userId);
    ChatParticipant saveParticipant(ChatParticipant participant);
    void deleteParticipant(UUID chatId, UUID userId);
}
