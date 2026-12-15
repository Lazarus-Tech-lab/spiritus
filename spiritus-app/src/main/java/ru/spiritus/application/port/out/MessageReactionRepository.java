package ru.spiritus.application.port.out;

import ru.spiritus.domain.MessageReaction;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: реакции на сообщения (#9). */
public interface MessageReactionRepository {
    Optional<MessageReaction> find(UUID messageId, UUID userId);
    /** Вставка или замена реакции пользователя на сообщение. */
    MessageReaction save(MessageReaction reaction);
    void delete(UUID messageId, UUID userId);
    List<MessageReaction> findByMessageId(UUID messageId);
    /** Пакетно для ленты — без N+1 по реакциям. */
    List<MessageReaction> findByMessageIds(Collection<UUID> messageIds);
}
