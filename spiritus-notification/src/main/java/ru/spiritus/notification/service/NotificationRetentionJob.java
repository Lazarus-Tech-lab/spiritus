package ru.spiritus.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.spiritus.notification.port.out.NotificationRepository;

import java.time.Duration;
import java.time.Instant;

/** Ретенция таблицы notifications: строки старше N дней удаляются (по умолчанию 30, раз в час). */
@Component
public class NotificationRetentionJob {
    private static final Logger log = LoggerFactory.getLogger(NotificationRetentionJob.class);

    private final NotificationRepository notificationRepository;
    private final Duration retention;

    public NotificationRetentionJob(NotificationRepository notificationRepository,
                                    @Value("${spiritus.notifications.retention-days:30}") long retentionDays) {
        this.notificationRepository = notificationRepository;
        this.retention = Duration.ofDays(Math.max(1, retentionDays));
    }

    @Scheduled(fixedDelayString = "${spiritus.notifications.retention-check-ms:3600000}", initialDelay = 60_000)
    public int purgeOld() {
        int deleted = notificationRepository.deleteCreatedBefore(Instant.now().minus(retention));
        if (deleted > 0) {
            log.info("notification retention: deleted {} rows older than {}", deleted, retention);
        }
        return deleted;
    }
}
