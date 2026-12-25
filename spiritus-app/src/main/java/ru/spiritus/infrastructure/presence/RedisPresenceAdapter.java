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
    private static final Duration MUSIC_TTL = Duration.ofSeconds(60);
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
    public void setMusic(UUID userId, String text) {
        try {
            redis.opsForValue().set("music:" + userId, text, MUSIC_TTL);
        } catch (RuntimeException e) {
            log.warn("music set failed for {}: {}", userId, e.getMessage());
        }
    }

    @Override
    public void clearMusic(UUID userId) {
        try {
            redis.delete("music:" + userId);
        } catch (RuntimeException e) {
            log.warn("music delete failed for {}: {}", userId, e.getMessage());
        }
    }

    /** #334: один MGET по music:{id}. */
    @Override
    public java.util.Map<UUID, String> musicAmong(java.util.Collection<UUID> userIds) {
        java.util.Map<UUID, String> result = new java.util.HashMap<>();
        if (userIds == null || userIds.isEmpty()) return result;
        java.util.List<UUID> ids = new java.util.ArrayList<>(new java.util.LinkedHashSet<>(userIds));
        try {
            java.util.List<String> values = redis.opsForValue().multiGet(ids.stream().map(id -> "music:" + id).toList());
            if (values == null) return result;
            for (int i = 0; i < ids.size() && i < values.size(); i++) {
                if (values.get(i) != null) result.put(ids.get(i), values.get(i));
            }
        } catch (RuntimeException e) {
            log.warn("music batch check failed: {}", e.getMessage());
        }
        return result;
    }

    /** #204: MGET по всем ключам presence вместо hasKey на каждого пользователя. */
    @Override
    public java.util.Set<UUID> onlineAmong(java.util.Collection<UUID> userIds) {
        java.util.Set<UUID> online = new java.util.HashSet<>();
        if (userIds == null || userIds.isEmpty()) return online;
        java.util.List<UUID> ids = new java.util.ArrayList<>(new java.util.LinkedHashSet<>(userIds));
        try {
            java.util.List<String> values = redis.opsForValue().multiGet(ids.stream().map(id -> "presence:" + id).toList());
            if (values == null) return online;
            for (int i = 0; i < ids.size() && i < values.size(); i++) {
                if (values.get(i) != null) online.add(ids.get(i));
            }
        } catch (RuntimeException e) {
            log.warn("presence batch check failed: {}", e.getMessage());
        }
        return online;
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
