package ru.spiritus.infrastructure.presence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.PresencePort;

import java.time.Duration;
import java.util.UUID;

/** Presence в Redis: ключ presence:{userId} с TTL ~150 с (продлевает клиент на переднем плане через /api/users/me/presence, #93). Ошибки Redis не ломают запрос. */
@Repository
public class RedisPresenceAdapter implements PresencePort {
    private static final Logger log = LoggerFactory.getLogger(RedisPresenceAdapter.class);
    private final StringRedisTemplate redis;
    private final Duration ttl;

    public RedisPresenceAdapter(StringRedisTemplate redis,
                                @Value("${spiritus.presence.ttl-seconds:150}") long ttlSeconds) {
        this.redis = redis;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    @Override
    public void touch(UUID userId) {
        try {
            redis.opsForValue().set("presence:" + userId, "online", ttl);
        } catch (RuntimeException e) {
            log.warn("presence touch failed for {}: {}", userId, e.getMessage());
        }
    }

    @Override
    public void delete(UUID userId) {
        try {
            redis.delete("presence:" + userId);
        } catch (RuntimeException e) {
            log.warn("presence delete failed for {}: {}", userId, e.getMessage());
        }
    }

    @Override
    public boolean isOnline(UUID userId) {
        try {
            return Boolean.TRUE.equals(redis.hasKey("presence:" + userId));
        } catch (RuntimeException e) {
            log.warn("presence check failed for {}: {}", userId, e.getMessage());
            return false;
        }
    }
}
