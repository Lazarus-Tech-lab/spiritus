package ru.spiritus.infrastructure.redis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.InlineStore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** Кеш inline-ответов и реестр queryId в Redis ({@code inline:cache:…}, {@code inline:q:…}). Сбои Redis не роняют запрос. */
@Component
@ConditionalOnProperty(name = "spiritus.bots.store", havingValue = "redis", matchIfMissing = true)
public class RedisInlineStore implements InlineStore {
    private static final Logger log = LoggerFactory.getLogger(RedisInlineStore.class);
    private final StringRedisTemplate redis;

    public RedisInlineStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String cacheKey(UUID botId, String query, String offset, UUID userId) {
        return "inline:cache:" + botId + ":" + sha256(query + "|" + offset) + ":" + (userId == null ? "all" : userId);
    }

    static String queryKey(UUID queryId) {
        return "inline:q:" + queryId;
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public Optional<String> getCache(UUID botId, String query, String offset, UUID userId) {
        try {
            return Optional.ofNullable(redis.opsForValue().get(cacheKey(botId, query, offset, userId)));
        } catch (RuntimeException e) {
            log.warn("inline cache read failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void putCache(UUID botId, String query, String offset, UUID userId, String json, Duration ttl) {
        try {
            redis.opsForValue().set(cacheKey(botId, query, offset, userId), json, ttl);
        } catch (RuntimeException e) {
            log.warn("inline cache write failed: {}", e.getMessage());
        }
    }

    @Override
    public void register(UUID queryId, String json, Duration ttl) {
        try {
            redis.opsForValue().set(queryKey(queryId), json, ttl);
        } catch (RuntimeException e) {
            log.error("inline queryId registration failed for {}: {}", queryId, e.getMessage());
        }
    }

    @Override
    public Optional<String> find(UUID queryId) {
        try {
            return Optional.ofNullable(redis.opsForValue().get(queryKey(queryId)));
        } catch (RuntimeException e) {
            log.error("inline queryId lookup failed for {}: {}", queryId, e.getMessage());
            return Optional.empty();
        }
    }
}
