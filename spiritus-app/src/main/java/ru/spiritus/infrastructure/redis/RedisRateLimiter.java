package ru.spiritus.infrastructure.redis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.RateLimiter;

import java.time.Duration;

/** Лимитер в Redis: INCR + EXPIRE при первом инкременте, ключ {@code rl:{key}}. Redis недоступен — пропускает (fail-open). */
@Component
@ConditionalOnProperty(name = "spiritus.bots.store", havingValue = "redis", matchIfMissing = true)
public class RedisRateLimiter implements RateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        String k = "rl:" + key;
        try {
            Long n = redis.opsForValue().increment(k);
            if (n == null) return true;
            if (n == 1L) redis.expire(k, window);
            return n <= limit;
        } catch (RuntimeException e) {
            log.warn("rate limiter unavailable for {}: {}", k, e.getMessage());
            return true;
        }
    }
}
