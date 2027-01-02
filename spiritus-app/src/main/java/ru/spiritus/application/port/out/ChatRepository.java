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
    /**
     * #575: ленивый touch updated_at при новом сообщении — условный UPDATE, только если
     * updated_at старше {@code at − 5 с} (не берём блокировку горячей строки на каждое сообщение).
     * Порядок списка чатов может отставать до 5 с.
     */
    void touchChatIfStale(UUID chatId, Instant at);
    Optional<Chat> findChatById(UUID chatId);
    List<Chat> findChatsByUserId(UUID userId, Instant cursorUpdatedAt, UUID cursorId, int limit);
    Optional<UUID> findDirectChatIdByPair(UUID userA, UUID userB);
    Optional<UUID> findSelfChatIdByUserId(UUID userId);
    Optional<UUID> findSecretChatIdByPair(UUID userA, UUID userB);
    /** #7: закреплённые чаты пользователя (сверху первой страницы списка). */
    List<Chat> findPinnedChatsByUserId(UUID userId);
    /** #253: каналы, где пользователь — OWNER или ADMIN (строки «Комментарии канала»). */
    List<Chat> findAdministeredChannels(UUID userId);
    List<ChatParticipant> findParticipants(UUID chatId);
    /** #757: id участников с админскими ролями (OWNER/ADMIN/POSTER) одним запросом. */
    List<UUID> findAdminUserIds(UUID chatId);
    /** Батч: участники сразу для нескольких чатов (устранение N+1 в списке чатов). */
    List<ChatParticipant> findParticipantsByChatIds(java.util.Collection<UUID> chatIds);
    Optional<ChatParticipant> findParticipant(UUID chatId, UUID userId);
    ChatParticipant saveParticipant(ChatParticipant participant);
    /** #254: число закреплённых чатов пользователя. */
    long countPinnedChats(UUID userId);
    void deleteParticipant(UUID chatId, UUID userId);
    /** #72: удалить сам чат (после очистки сообщений и участников). */
    void deleteChat(UUID chatId);
}
