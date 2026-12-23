package ru.spiritus.notification.port.out;

import ru.spiritus.notification.domain.Notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Порт: NotificationRepository (arch_repo_notification). */
public interface NotificationRepository {
    Notification save(Notification notification);
    boolean existsByMessageIdAndRecipientId(UUID messageId, UUID recipientId);
    /** #313: кому уже создано уведомление по сообщению — одним запросом (дедуп повторной доставки). */
    java.util.Set<UUID> recipientIdsByMessageId(UUID messageId);
    /** #313: сохранить пачкой. */
    List<Notification> saveAll(List<Notification> notifications);
    List<Notification> findUnreadByRecipientId(UUID recipientId);
    /** Снапшот для SSE: только непрочитанные новее since, не больше limit (свежие первыми). */
    List<Notification> findRecentUnreadByRecipientId(UUID recipientId, Instant since, int limit);
    /** Ретенция: удалить уведомления старше before. */
    int deleteCreatedBefore(Instant before);
}
