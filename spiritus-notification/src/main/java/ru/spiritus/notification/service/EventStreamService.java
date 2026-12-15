package ru.spiritus.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.spiritus.notification.port.out.LastSeenWriter;
import ru.spiritus.notification.port.out.PresencePort;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** EventStreamService (SSE-хаб): реестр подписок по userId, heartbeat ~60 c (реже будит радио телефона), публикация.
 *  Заодно держит дешёвый presence: подписка/heartbeat ставят presence:{userId} в Redis (TTL ~150 с);
 *  отключение последней подписки удаляет ключ и пишет User.lastSeenAt в БД. */
@Service
public class EventStreamService {
    private static final Logger log = LoggerFactory.getLogger(EventStreamService.class);

    private final Map<UUID, Set<SseEmitter>> emittersByUser = new ConcurrentHashMap<>();
    private final PresencePort presencePort;
    private final LastSeenWriter lastSeenWriter;

    public EventStreamService(PresencePort presencePort, LastSeenWriter lastSeenWriter) {
        this.presencePort = presencePort;
        this.lastSeenWriter = lastSeenWriter;
    }

    public SseEmitter subscribe(UUID userId) {
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(30).toMillis());
        Set<SseEmitter> set = emittersByUser.computeIfAbsent(userId,
                k -> Collections.newSetFromMap(new ConcurrentHashMap<>()));
        set.add(emitter);
        emitter.onCompletion(() -> onDisconnect(userId, emitter));
        emitter.onTimeout(() -> onDisconnect(userId, emitter));
        emitter.onError((ex) -> onDisconnect(userId, emitter));
        touchPresenceOnSubscribe(userId);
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
            touchPresenceOnHeartbeat(userId);
            for (SseEmitter emitter : Set.copyOf(set)) {
                try {
                    emitter.send(SseEmitter.event().comment("heartbeat"));
                } catch (IOException | IllegalStateException e) {
                    onDisconnect(userId, emitter);
                }
            }
        });
    }

    /** При подписке ставим presence-ключ в Redis (дальше продлевает heartbeat). */
    public void touchPresenceOnSubscribe(UUID userId) {
        presencePort.touch(userId);
    }

    /** Каждые ~60 с продлеваем presence:{userId} (TTL 150 с), пока подписка жива. */
    public void touchPresenceOnHeartbeat(UUID userId) {
        presencePort.touch(userId);
    }

    public int subscriptionCount(UUID userId) {
        Set<SseEmitter> set = emittersByUser.get(userId);
        return set == null ? 0 : set.size();
    }

    public boolean isOnline(UUID userId) {
        return subscriptionCount(userId) > 0;
    }

    /** Disconnect-подписки: для последней — удалить presence-ключ и записать lastSeenAt. */
    void onDisconnect(UUID userId, SseEmitter emitter) {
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
            // Disconnect последней подписки: ключ удаляем, lastSeenAt пишем в БД.
            try {
                presencePort.delete(userId);
            } catch (RuntimeException e) {
                log.warn("presence delete failed for {}: {}", userId, e.getMessage());
            }
            try {
                lastSeenWriter.markSeen(userId, Instant.now());
            } catch (RuntimeException e) {
                log.warn("lastSeenAt update failed for {}: {}", userId, e.getMessage());
            }
        }
    }
}
