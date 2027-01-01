package ru.spiritus.application.port.out;

import ru.spiritus.domain.Message;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Порт: MessageRepository (arch_repo_message). */
public interface MessageRepository {
    /** Фильтр истории: NONE — все; MEDIA/LINKS/DOCUMENTS — вкладки поиска. */
    enum Filter { NONE, MEDIA, LINKS, DOCUMENTS }
    /** #424: область ленты по темам форума. */
    enum TopicScope { ALL, GENERAL, TOPIC }

    Message save(Message message);
    Optional<Message> findById(UUID id);

    /** #204: батч по id (порядок не гарантирован, отсутствующие пропускаются). */
    List<Message> findAllById(java.util.Collection<UUID> ids);
    /** История: after — возрастающе после момента; before/без курсора — последние N по возрастанию. */
    default List<Message> findHistory(UUID chatId, Instant before, Instant after, int limit, Filter filter) {
        return findHistory(chatId, before, after, limit, filter, TopicScope.ALL, null);
    }
    /** #424: то же с областью тем: ALL — вся лента; GENERAL — сообщения без темы; TOPIC — только тема topicId. */
    List<Message> findHistory(UUID chatId, Instant before, Instant after, int limit, Filter filter,
                              TopicScope scope, UUID topicId);
    /** Подстрока по body без учёта регистра, новейшие первыми; курсор — (createdAt,id) последнего результата. */
    List<Message> searchByBody(UUID chatId, String normalizedLowerQuery, Instant cursorAt, UUID cursorId, int limit);
    /** Комментарии к посту (parentMessageId), хронологический порядок; курсор — после указанной позиции. */
    List<Message> findComments(UUID chatId, UUID postId, Instant cursorAt, UUID cursorId, int limit);
    /** #253: комментарии всех постов канала, новейшие первыми, без удалённых; курсор — после (createdAt,id). */
    List<Message> findChannelComments(UUID chatId, Instant cursorAt, UUID cursorId, int limit);
    /** #253: последний комментарий каждого канала (каналы без комментариев пропускаются). */
    Map<UUID, Message> findLastCommentsByChatIds(Collection<UUID> chatIds);
    /** #253: непрочитанные комментарии по каналам: chatId -> (postId -> число). */
    Map<UUID, Map<UUID, Long>> countUnreadCommentsByChatIds(UUID readerId, Collection<UUID> chatIds);
    long countComments(UUID postId);
    /** Батч числа комментариев к постам (устранение N+1 в ленте). */
    Map<UUID, Long> countCommentsByPostIds(Collection<UUID> postIds);
    /** #83: батч непрочитанных комментариев для постов БЕЗ отметки прочтения (непрочитаны все, кроме своих/удалённых). */
    Map<UUID, Long> countUnreadCommentsAll(UUID readerId, Collection<UUID> postIds);
    /** #83: батч непрочитанных комментариев для постов С отметкой прочтения (только после read_at). */
    Map<UUID, Long> countUnreadCommentsAfterRead(UUID readerId, Collection<UUID> postIds);
    Optional<Message> findLastByChatId(UUID chatId);
    /** #748: сообщение по номеру в чате (message_id Bot API). */
    Optional<Message> findByChatSeq(UUID chatId, long chatSeq);
    /** Батч последних сообщений по чатам (устранение N+1 в списке чатов). */
    Map<UUID, Message> findLastByChatIds(Collection<UUID> chatIds);
    long countUnread(UUID chatId, UUID readerId, Instant lastReadAt);
    /** Батч непрочитанных по чатам (lastReadAt берётся из участника). */
    Map<UUID, Long> countUnreadByChatIds(UUID readerId, Collection<UUID> chatIds);
    /** #629: батч непрочитанных для форумов: после max(lastReadAt участника, прочтение темы; для General — её прочтение). */
    Map<UUID, Long> countUnreadForumByChatIds(UUID readerId, Collection<UUID> chatIds);
    /** Истекшие SECRET-сообщения (expiresAt <= now) для cleanup. */
    List<Message> findExpiredSecretMessages(Instant now);
    /** #313: то же, не больше [limit] за раз (очистка порциями, без длинной транзакции). */
    default List<Message> findExpiredSecretMessages(Instant now, int limit) {
        List<Message> all = findExpiredSecretMessages(now);
        return all.size() <= limit ? all : all.subList(0, limit);
    }
    /** Полное удаление строки сообщения (cleanup SECRET); уведомления и вложения удаляются сервисом отдельно. */
    void delete(Message message);
    void deleteNotificationsByMessageId(UUID messageId);
    /** Пометить прочитанными уведомления получателя по чату, созданные не позже upTo. */
    int markNotificationsRead(UUID recipientId, UUID chatId, Instant upTo);

    // ---- #7: закреплённое сообщение чата (одно на чат) ----
    Optional<Message> findPinnedMessage(UUID chatId);
    /** Батч для списка чатов: chatId → закреплённое сообщение. */
    Map<UUID, Message> findPinnedMessagesByChatIds(Collection<UUID> chatIds);
    void pinMessage(UUID chatId, UUID messageId, UUID pinnedBy, Instant at);
    void unpinMessage(UUID chatId);
    /** Очистить историю (#7): мягко удалить все сообщения чата; вернуть число удалённых. */
    int softDeleteAllInChat(UUID chatId, Instant now);
    /** Уведомления чата (после очистки истории счётчики непрочитанного не должны висеть). */
    int deleteNotificationsByChatId(UUID chatId);
    /** #72: все сообщения чата (включая мягко удалённые) для физического удаления при удалении чата. */
    List<Message> findAllInChat(UUID chatId, int limit);

    // ---- #31: идемпотентность очереди исходящих (B8) ----
    /** Уже отправленное сообщение по ключу (sender, chat, clientNonce); пусто — ключ не использовался. */
    Optional<Message> findByClientNonce(UUID senderId, UUID chatId, String clientNonce);
    /** Запомнить ключ идемпотентности (в одной TX с созданием сообщения). */
    void saveClientNonce(UUID senderId, UUID chatId, String clientNonce, UUID messageId);

    /** #696: есть ли в чате сообщение не от senderId (человек уже писал — боту можно отвечать). */
    boolean existsFromOtherSender(UUID chatId, UUID senderId);
}
