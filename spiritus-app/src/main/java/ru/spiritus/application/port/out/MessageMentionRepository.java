package ru.spiritus.application.port.out;

import ru.spiritus.domain.MessageMention;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Порт: упоминания в сообщениях (#25). */
public interface MessageMentionRepository {
    /** Полная замена набора упоминаний сообщения (отправка/правка/пересылка разбора). */
    void replaceForMessage(UUID messageId, Collection<UUID> userIds, Instant at);

    List<MessageMention> findByMessageId(UUID messageId);

    /** Непрочитанные упоминания пользователя в чате: сообщения после lastReadAt (null — все), не удалённые. */
    long countUnreadMentions(UUID chatId, UUID userId, Instant lastReadAt);
    /** Батч непрочитанных упоминаний по чатам (lastReadAt берётся из участника). */
    java.util.Map<UUID, Long> countUnreadMentionsByChatIds(UUID userId, java.util.Collection<UUID> chatIds);
    /** #677: батч непрочитанных упоминаний для форумов — с учётом прочтения тем (как countUnreadForumByChatIds). */
    java.util.Map<UUID, Long> countUnreadForumMentionsByChatIds(UUID userId, java.util.Collection<UUID> chatIds);
}
