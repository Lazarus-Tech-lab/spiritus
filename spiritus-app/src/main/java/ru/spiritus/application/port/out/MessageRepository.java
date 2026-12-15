package ru.spiritus.application.port.out;

import ru.spiritus.domain.Message;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: MessageRepository (arch_repo_message). */
public interface MessageRepository {
    /** Фильтр истории: NONE — все; MEDIA/LINKS/DOCUMENTS — вкладки поиска. */
    enum Filter { NONE, MEDIA, LINKS, DOCUMENTS }

    Message save(Message message);
    Optional<Message> findById(UUID id);
    /** История: after — возрастающе после момента; before/без курсора — последние N по возрастанию. */
    List<Message> findHistory(UUID chatId, Instant before, Instant after, int limit, Filter filter);
    /** Подстрока по body без учёта регистра, новейшие первыми; курсор — (createdAt,id) последнего результата. */
    List<Message> searchByBody(UUID chatId, String normalizedLowerQuery, Instant cursorAt, UUID cursorId, int limit);
    /** Комментарии к посту (parentMessageId), хронологический порядок; курсор — после указанной позиции. */
    List<Message> findComments(UUID chatId, UUID postId, Instant cursorAt, UUID cursorId, int limit);
    long countComments(UUID postId);
    Optional<Message> findLastByChatId(UUID chatId);
    long countUnread(UUID chatId, UUID readerId, Instant lastReadAt);
    /** Истекшие SECRET-сообщения (expiresAt <= now) для cleanup. */
    List<Message> findExpiredSecretMessages(Instant now);
    /** Полное удаление строки сообщения (cleanup SECRET); уведомления и вложения удаляются сервисом отдельно. */
    void delete(Message message);
    void deleteNotificationsByMessageId(UUID messageId);
    /** Пометить прочитанными уведомления получателя по чату, созданные не позже upTo. */
    int markNotificationsRead(UUID recipientId, UUID chatId, Instant upTo);
}
