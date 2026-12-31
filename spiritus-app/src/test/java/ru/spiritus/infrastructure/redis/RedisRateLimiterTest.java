package ru.spiritus.infrastructure.redis;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** #715: INCR + EXPIRE при первом инкременте; сбой Redis — fail-open. */
class RedisRateLimiterTest {
    @Test
    @SuppressWarnings("unchecked")
    void incrementsAndExpiresOnlyOnFirstHit() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment("rl:callback:u:s")).thenReturn(1L, 2L, 3L);
        RedisRateLimiter limiter = new RedisRateLimiter(redis);

        assertTrue(limiter.tryAcquire("callback:u:s", 2, Duration.ofSeconds(1)));
        assertTrue(limiter.tryAcquire("callback:u:s", 2, Duration.ofSeconds(1)));
        assertFalse(limiter.tryAcquire("callback:u:s", 2, Duration.ofSeconds(1)));
        verify(redis, times(1)).expire("rl:callback:u:s", Duration.ofSeconds(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisDownFailsOpen() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertTrue(new RedisRateLimiter(redis).tryAcquire("k", 1, Duration.ofSeconds(1)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void repairsKeyWithoutTtl() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment("rl:k")).thenReturn(7L);
        when(redis.getExpire("rl:k")).thenReturn(-1L);

        assertFalse(new RedisRateLimiter(redis).tryAcquire("k", 5, Duration.ofSeconds(1)));
        verify(redis).expire("rl:k", Duration.ofSeconds(1));
    }
}
