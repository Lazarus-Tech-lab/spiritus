package ru.spiritus.notification.port.out;

import ru.spiritus.notification.domain.Notification;

import java.util.List;
import java.util.UUID;

/** Порт: NotificationRepository (arch_repo_notification). */
public interface NotificationRepository {
    Notification save(Notification notification);
    boolean existsByMessageIdAndRecipientId(UUID messageId, UUID recipientId);
    List<Notification> findUnreadByRecipientId(UUID recipientId);
}
