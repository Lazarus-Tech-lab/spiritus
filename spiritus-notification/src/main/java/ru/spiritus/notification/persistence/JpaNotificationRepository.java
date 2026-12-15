package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.notification.persistence.entity.NotificationJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaNotificationRepository extends JpaRepository<NotificationJpaEntity, UUID> {
    boolean existsByMessageIdAndRecipientId(UUID messageId, UUID recipientId);
    List<NotificationJpaEntity> findByRecipientIdAndReadFalseOrderByCreatedAtDesc(UUID recipientId);
}
