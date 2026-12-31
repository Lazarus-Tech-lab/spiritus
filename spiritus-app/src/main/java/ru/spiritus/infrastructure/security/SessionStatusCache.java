package ru.spiritus.infrastructure.security;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.UserSessionRepository;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * #252: активна ли сессия access JWT (claim sid). Access-токен stateless и живёт до 25 мин — без этой
 * проверки отозванная («Завершить сеанс») сессия продолжала работать до истечения refresh-токена.
 * Ответ кэшируется на 30 с, чтобы не ходить в БД на каждый запрос: отзыв срабатывает не позже чем через 30 с.
 */
@Component
public class SessionStatusCache {
    static final long TTL_MS = 30_000;
    private static final int MAX_ENTRIES = 10_000;

    private record Entry(long checkedAt, boolean active) {}

    private final UserSessionRepository sessions;
    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();

    public SessionStatusCache(UserSessionRepository sessions) { this.sessions = sessions; }

    /** Токен без sid (старые токены) — считаем активным: решает срок жизни токена. */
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

    /** Сбросить кэш сессии (после отзыва — сразу, без ожидания TTL). */
    public void evict(UUID sessionId) { if (sessionId != null) cache.remove(sessionId); }

    /** Сбросить весь кэш (выход со всех устройств). */
    public void clear() { cache.clear(); }

    /**
     * #691: сеанс завершён кнопкой в уведомлении от @spiritus — отзыв действует сразу.
     * После коммита: иначе параллельный запрос успел бы закэшировать ещё активную сессию.
     */
    @org.springframework.transaction.event.TransactionalEventListener(
            phase = org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSessionRevoked(ru.spiritus.application.event.SessionRevoked e) { evict(e.sessionId()); }
}
