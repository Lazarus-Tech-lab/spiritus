package ru.spiritus.notification.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.notification.persistence.entity.NotificationJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface JpaNotificationRepository extends JpaRepository<NotificationJpaEntity, UUID> {
    boolean existsByMessageIdAndRecipientId(UUID messageId, UUID recipientId);
    List<NotificationJpaEntity> findByRecipientIdAndReadFalseOrderByCreatedAtDesc(UUID recipientId);
    List<NotificationJpaEntity> findByRecipientIdAndReadFalseAndCreatedAtAfterOrderByCreatedAtDesc(
            UUID recipientId, Instant after, Pageable pageable);

    @Modifying
    @Query("delete from NotificationJpaEntity n where n.createdAt < :before")
    int deleteCreatedBefore(@Param("before") Instant before);
}
