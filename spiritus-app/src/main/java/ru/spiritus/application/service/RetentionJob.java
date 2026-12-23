package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.RetentionPort;

import java.time.Duration;
import java.time.Instant;

/**
 * #313 (P1 #11): раз в час чистит служебные строки, которые иначе копятся бессрочно:
 * ключи идемпотентности очереди исходящих (старше 30 дней — клиент столько не повторяет), истёкшие и отозванные
 * сессии устройств (старше 30 дней; отсутствующая сессия и так считается неактивной), брошенные дозагрузки файлов
 * (не обновлялись сутки) вместе с временными файлами на диске.
 */
@Component
public class RetentionJob {
    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);
    static final int UPLOAD_BATCH = 200;

    private final RetentionPort retention;
    private final AttachmentService attachments;
    private final Duration dedupTtl;
    private final Duration sessionTtl;
    private final Duration uploadTtl;

    public RetentionJob(RetentionPort retention, AttachmentService attachments,
                        @Value("${spiritus.retention.send-dedup-days:30}") long dedupDays,
                        @Value("${spiritus.retention.dead-session-days:30}") long sessionDays,
                        @Value("${spiritus.retention.stale-upload-hours:24}") long uploadHours) {
        this.retention = retention;
        this.attachments = attachments;
        this.dedupTtl = Duration.ofDays(Math.max(1, dedupDays));
        this.sessionTtl = Duration.ofDays(Math.max(1, sessionDays));
        this.uploadTtl = Duration.ofHours(Math.max(1, uploadHours));
    }

    @Scheduled(fixedDelayString = "${spiritus.retention.check-ms:3600000}", initialDelay = 120_000)
    public void run() {
        Instant now = Instant.now();
        try {
            int dedup = retention.deleteSendDedupBefore(now.minus(dedupTtl));
            int sessions = retention.deleteDeadSessionsBefore(now.minus(sessionTtl));
            int uploads = 0, batch;
            do {
                batch = attachments.purgeStaleUploads(now.minus(uploadTtl), UPLOAD_BATCH);
                uploads += batch;
            } while (batch == UPLOAD_BATCH);
            if (dedup + sessions + uploads > 0) {
                log.info("retention: send-dedup {}, dead sessions {}, stale uploads {}", dedup, sessions, uploads);
            }
        } catch (RuntimeException e) {
            log.warn("retention failed: {}", e.getMessage());
        }
    }
}
