package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatBackgroundJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #318: фоны чатов. */
public interface JpaChatBackgroundRepository extends JpaRepository<ChatBackgroundJpaEntity, UUID> {
    List<ChatBackgroundJpaEntity> findByUserId(UUID userId);
    Optional<ChatBackgroundJpaEntity> findByUserIdAndChatId(UUID userId, UUID chatId);
    Optional<ChatBackgroundJpaEntity> findByUserIdAndChatIdIsNull(UUID userId);
}
