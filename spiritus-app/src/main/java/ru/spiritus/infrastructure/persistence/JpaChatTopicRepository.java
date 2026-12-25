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

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update ChatTopicJpaEntity t set t.lastMessageAt = :at where t.id = :id and (t.lastMessageAt is null or t.lastMessageAt < :at)")
    int touchLastMessage(@org.springframework.data.repository.query.Param("id") UUID id, @org.springframework.data.repository.query.Param("at") java.time.Instant at);
}
