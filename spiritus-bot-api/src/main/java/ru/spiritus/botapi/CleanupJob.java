package ru.spiritus.botapi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/** Удаляет неподтверждённые обновления старше срока хранения (Telegram — 24 ч). */
@Component
public class CleanupJob {
    private static final Logger log = LoggerFactory.getLogger(CleanupJob.class);

    private final BotStore store;
    private final long retentionHours;

    public CleanupJob(BotStore store, @Value("${spiritus.bot-api.retention-hours:24}") long retentionHours) {
        this.store = store;
        this.retentionHours = retentionHours;
    }

    @Scheduled(fixedDelayString = "${spiritus.bot-api.cleanup-interval-ms:600000}", initialDelay = 60_000)
    public void run() {
        int n = cleanup(Instant.now());
        if (n > 0) log.info("bot_updates: removed {} old rows", n);
    }

    int cleanup(Instant now) {
        return store.deleteOlderThan(now.minus(Duration.ofHours(retentionHours)));
    }
}
