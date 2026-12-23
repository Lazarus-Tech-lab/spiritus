package ru.spiritus.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.spiritus.notification.port.out.LastSeenWriter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** EventStreamService (SSE-хаб): реестр подписок по userId, heartbeat ~60 c (реже будит радио телефона), публикация.
 *  Presence здесь больше не держится (#93): online ставит только клиент на переднем плане (POST /api/users/me/presence),
 *  иначе фоновый SSE-демон Android держал бы пользователя «в сети» постоянно. Отключение последней подписки
 *  пишет User.lastSeenAt в БД как страховку (приложение убили без onStop). */
@Service
public class EventStreamService {
    private static final Logger log = LoggerFactory.getLogger(EventStreamService.class);

    private final Map<UUID, Set<SseEmitter>> emittersByUser = new ConcurrentHashMap<>();
    private final LastSeenWriter lastSeenWriter;

    public EventStreamService(LastSeenWriter lastSeenWriter) {
        this.lastSeenWriter = lastSeenWriter;
    }

    /** #252: проверка сессии потока; без неё (тесты) потоки не закрываются по отзыву. */
    private java.util.function.Predicate<UUID> sessionActive = sid -> true;
    /** Сессия каждого потока — чтобы закрыть потоки отозванной сессии. */
    private final Map<SseEmitter, UUID> sessionByEmitter = new ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSessionStatus(ru.spiritus.notification.security.SessionStatusCache cache) {
        this.sessionActive = cache::isActive;
    }

    public SseEmitter subscribe(UUID userId, UUID sessionId) {
        SseEmitter emitter = subscribe(userId);
        if (sessionId != null) sessionByEmitter.put(emitter, sessionId);
        return emitter;
    }

    public SseEmitter subscribe(UUID userId) {
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(30).toMillis());
        Set<SseEmitter> set = emittersByUser.computeIfAbsent(userId,
                k -> Collections.newSetFromMap(new ConcurrentHashMap<>()));
        set.add(emitter);
        emitter.onCompletion(() -> onDisconnect(userId, emitter));
        emitter.onTimeout(() -> onDisconnect(userId, emitter));
        emitter.onError((ex) -> onDisconnect(userId, emitter));
        return emitter;
    }

    public void publish(UUID userId, String eventName, Object data) {
        Set<SseEmitter> set = emittersByUser.get(userId);
        if (set == null || set.isEmpty()) return;
        for (SseEmitter emitter : Set.copyOf(set)) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data));
            } catch (IOException | IllegalStateException e) {
                log.debug("sse publish failed for user {}: {}", userId, e.getMessage());
                onDisconnect(userId, emitter);
            }
        }
    }

    public boolean sendToEmitter(SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data));
            return true;
        } catch (IOException | IllegalStateException e) {
            return false;
        }
    }

    @Scheduled(fixedDelayString = "${spiritus.sse.heartbeat-ms:60000}")
    public void heartbeat() {
        emittersByUser.forEach((userId, set) -> {
            if (set.isEmpty()) return;
            for (SseEmitter emitter : Set.copyOf(set)) {
                // #252: сессию завершили на другом устройстве — поток закрываем.
                UUID sid = sessionByEmitter.get(emitter);
                if (sid != null && !sessionActive.test(sid)) {
                    sessionByEmitter.remove(emitter);
                    onDisconnect(userId, emitter);
                    try { emitter.complete(); } catch (RuntimeException ignored) { }
                    continue;
                }
                try {
                    emitter.send(SseEmitter.event().comment("heartbeat"));
                } catch (IOException | IllegalStateException e) {
                    onDisconnect(userId, emitter);
                }
            }
        });
    }

    public int subscriptionCount(UUID userId) {
        Set<SseEmitter> set = emittersByUser.get(userId);
        return set == null ? 0 : set.size();
    }

    public boolean isOnline(UUID userId) {
        return subscriptionCount(userId) > 0;
    }

    /** Disconnect-подписки: для последней — записать lastSeenAt (presence снимает клиент, #93). */
    void onDisconnect(UUID userId, SseEmitter emitter) {
        sessionByEmitter.remove(emitter);
        Set<SseEmitter> set = emittersByUser.get(userId);
        boolean removed = set != null && set.remove(emitter);
        if (!removed) {
            return;
        }
        boolean lastSubscription = set.isEmpty();
        if (lastSubscription) {
            emittersByUser.remove(userId, set);
        }
        try { emitter.complete(); } catch (RuntimeException ignored) {}
        if (lastSubscription) {
            // Disconnect последней подписки: страховка на случай, если приложение убили без onStop.
            try {
                lastSeenWriter.markSeen(userId, Instant.now());
            } catch (RuntimeException e) {
                log.warn("lastSeenAt update failed for {}: {}", userId, e.getMessage());
            }
        }
    }
}
