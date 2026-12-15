package ru.spiritus.notification.persistence;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import ru.spiritus.notification.domain.Notification;
import ru.spiritus.notification.port.out.NotificationRepository;

import java.util.List;
import java.util.UUID;

@Repository
public class NotificationRepositoryAdapter implements NotificationRepository {
    private final JpaNotificationRepository jpa;

    public NotificationRepositoryAdapter(JpaNotificationRepository jpa) { this.jpa = jpa; }

    @Override public Notification save(Notification notification) {
        try {
            return toDomain(jpa.save(toEntity(notification)));
        } catch (DataIntegrityViolationException e) {
            // Гонка идемпотентности (messageId+recipientId): событие уже обработано.
            throw e;
        }
    }
    @Override public boolean existsByMessageIdAndRecipientId(UUID messageId, UUID recipientId) {
        return messageId != null && jpa.existsByMessageIdAndRecipientId(messageId, recipientId);
    }
    @Override public List<Notification> findUnreadByRecipientId(UUID recipientId) {
        return jpa.findByRecipientIdAndReadFalseOrderByCreatedAtDesc(recipientId).stream()
                .map(NotificationRepositoryAdapter::toDomain).toList();
    }

    static ru.spiritus.notification.persistence.entity.NotificationJpaEntity toEntity(Notification n) {
        return new ru.spiritus.notification.persistence.entity.NotificationJpaEntity(
                n.getId(), n.getRecipientId(), n.getChatId(), n.getMessageId(), n.getType(), n.isRead(), n.getCreatedAt());
    }
    static Notification toDomain(ru.spiritus.notification.persistence.entity.NotificationJpaEntity e) {
        return new Notification(e.getId(), e.getRecipientId(), e.getChatId(), e.getMessageId(), e.getType(), e.isRead(), e.getCreatedAt());
    }
}
