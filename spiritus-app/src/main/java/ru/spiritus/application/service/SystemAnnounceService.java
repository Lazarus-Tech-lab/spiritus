package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.SystemAnnouncementRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.User;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * #691: объявление администратора всем людям (kind=USER) от @spiritus. Идемпотентно по key; рассылка идёт в фоне,
 * батчами по 500 id, после того как запись об объявлении закоммичена.
 */
@Service
public class SystemAnnounceService {
    private static final Logger log = LoggerFactory.getLogger(SystemAnnounceService.class);
    static final int BATCH = 500;

    public record Result(boolean created, long recipients) {}

    private final SystemAnnouncementRepository announcements;
    private final UserRepository users;
    private final SystemNotifier notifier;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "system-announce");
        t.setDaemon(true);
        return t;
    });

    public SystemAnnounceService(SystemAnnouncementRepository announcements, UserRepository users,
                                 SystemNotifier notifier) {
        this.announcements = announcements;
        this.users = users;
        this.notifier = notifier;
    }

    public Result announce(UUID adminId, String text, String key) {
        User admin = users.findById(adminId).orElseThrow(() -> ApiException.forbidden("admin role required"));
        if (!admin.isAdmin()) throw ApiException.forbidden("admin role required");
        if (text == null || text.isBlank() || text.length() > MessageService.MAX_BODY_LENGTH) {
            throw ApiException.validation("text must be 1.." + MessageService.MAX_BODY_LENGTH + " characters");
        }
        if (key == null || key.isBlank() || key.length() > 128) {
            throw ApiException.validation("key must be 1..128 characters");
        }
        String k = key.trim();
        if (!announcements.createIfAbsent(k, text, adminId)) return new Result(false, 0);
        long total = users.countHumans();
        executor.execute(() -> broadcast(text));
        return new Result(true, total);
    }

    void broadcast(String text) {
        UUID after = null;
        int sent = 0;
        while (true) {
            List<UUID> ids = users.findHumanIdsAfter(after, BATCH);
            if (ids.isEmpty()) break;
            for (UUID id : ids) {
                try {
                    notifier.send(id, text, null);
                    sent++;
                } catch (RuntimeException e) {
                    log.warn("объявление не доставлено user={}: {}", id, e.toString());
                }
            }
            after = ids.get(ids.size() - 1);
            if (ids.size() < BATCH) break;
        }
        log.info("объявление разослано: {} получателей", sent);
    }
}
