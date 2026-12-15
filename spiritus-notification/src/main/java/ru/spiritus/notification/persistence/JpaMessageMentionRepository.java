package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.notification.persistence.entity.MessageMentionJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JpaMessageMentionRepository extends JpaRepository<MessageMentionJpaEntity, UUID> {
    boolean existsByMessageIdAndUserId(UUID messageId, UUID userId);
    List<MessageMentionJpaEntity> findByMessageIdIn(Collection<UUID> messageIds);
}
