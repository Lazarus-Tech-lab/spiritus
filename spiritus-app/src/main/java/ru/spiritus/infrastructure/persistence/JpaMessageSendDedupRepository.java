package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.MessageSendDedupJpaEntity;

import java.util.Optional;
import java.util.UUID;

/** #31: ключи идемпотентности очереди исходящих (B8). */
public interface JpaMessageSendDedupRepository extends JpaRepository<MessageSendDedupJpaEntity, UUID> {
    Optional<MessageSendDedupJpaEntity> findFirstBySenderIdAndChatIdAndClientNonce(
            UUID senderId, UUID chatId, String clientNonce);
}
