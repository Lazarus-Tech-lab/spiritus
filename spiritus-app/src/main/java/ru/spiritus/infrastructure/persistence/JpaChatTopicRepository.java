package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatTopicJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #424: темы форума. */
public interface JpaChatTopicRepository extends JpaRepository<ChatTopicJpaEntity, UUID> {
    List<ChatTopicJpaEntity> findByChatIdAndDeletedAtIsNull(UUID chatId);
    Optional<ChatTopicJpaEntity> findFirstByChatIdAndGeneralTrue(UUID chatId);
    Optional<ChatTopicJpaEntity> findByIdAndDeletedAtIsNull(UUID id);

    /** #750: следующий номер темы чата (учитывает и удалённые темы — UNIQUE(chat_id, thread_num) общий). */
    @org.springframework.data.jpa.repository.Query("select coalesce(max(t.threadNum), 1) from ChatTopicJpaEntity t where t.chatId = :chatId")
    long maxThreadNum(@org.springframework.data.repository.query.Param("chatId") UUID chatId);

    /** #750: сериализует выдачу номеров в чате (блокировка строки чата до конца транзакции). */
    @org.springframework.data.jpa.repository.Query(value = "select id from chats where id = :chatId for update", nativeQuery = true)
    List<Object> lockChat(@org.springframework.data.repository.query.Param("chatId") UUID chatId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update ChatTopicJpaEntity t set t.lastMessageAt = :at where t.id = :id and (t.lastMessageAt is null or t.lastMessageAt < :at)")
    int touchLastMessage(@org.springframework.data.repository.query.Param("id") UUID id, @org.springframework.data.repository.query.Param("at") java.time.Instant at);
}
