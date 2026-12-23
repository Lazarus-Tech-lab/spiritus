package ru.spiritus.notification.security;

import org.springframework.stereotype.Component;
import ru.spiritus.notification.persistence.JpaUserSessionRepository;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * #252: активна ли сессия (claim sid) — для подключения к SSE и закрытия потоков отозванной сессии.
 * Кэш 30 с: отзыв на другом устройстве закрывает поток на ближайшем heartbeat (~60 с).
 */
@Component
public class SessionStatusCache {
    static final long TTL_MS = 30_000;
    private static final int MAX_ENTRIES = 10_000;

    private record Entry(long checkedAt, boolean active) {}

    private final JpaUserSessionRepository sessions;
    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();

    public SessionStatusCache(JpaUserSessionRepository sessions) { this.sessions = sessions; }

    public boolean isActive(UUID sessionId) {
        if (sessionId == null) return true;
        long now = System.currentTimeMillis();
        Entry e = cache.get(sessionId);
        if (e != null && now - e.checkedAt() < TTL_MS) return e.active();
        boolean active = sessions.findById(sessionId).map(s -> s.isActive(Instant.now())).orElse(false);
        if (cache.size() > MAX_ENTRIES) cache.clear();
        cache.put(sessionId, new Entry(now, active));
        return active;
    }
}
