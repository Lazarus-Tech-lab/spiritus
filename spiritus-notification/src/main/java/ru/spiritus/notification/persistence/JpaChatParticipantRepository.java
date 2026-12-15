package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.notification.persistence.entity.ChatParticipantJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaChatParticipantRepository extends JpaRepository<ChatParticipantJpaEntity, UUID> {
    List<ChatParticipantJpaEntity> findByChatId(UUID chatId);
}
