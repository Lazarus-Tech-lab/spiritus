package ru.spiritus.infrastructure.redis;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** #715: ключи и TTL кеша/реестра inline в Redis; сбои Redis не бросают исключений. */
class RedisInlineStoreTest {
    @SuppressWarnings("unchecked")
    private static ValueOperations<String, String> ops(StringRedisTemplate redis) {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        return ops;
    }

    @Test
    void keysAndTtl() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = ops(redis);
        RedisInlineStore store = new RedisInlineStore(redis);
        UUID bot = UUID.randomUUID(), user = UUID.randomUUID(), q = UUID.randomUUID();

        store.putCache(bot, "cats", "", null, "{}", Duration.ofSeconds(300));
        store.putCache(bot, "cats", "", user, "{}", Duration.ofSeconds(60));
        store.register(q, "{\"a\":1}", Duration.ofMinutes(10));

        String shared = RedisInlineStore.cacheKey(bot, "cats", "", null);
        String personal = RedisInlineStore.cacheKey(bot, "cats", "", user);
        assertTrue(shared.startsWith("inline:cache:" + bot + ":"));
        assertTrue(shared.endsWith(":all"));
        assertTrue(personal.endsWith(":" + user));
        assertNotEquals(RedisInlineStore.cacheKey(bot, "cats", "1", null), shared);
        verify(ops).set(shared, "{}", Duration.ofSeconds(300));
        verify(ops).set(personal, "{}", Duration.ofSeconds(60));
        verify(ops).set("inline:q:" + q, "{\"a\":1}", Duration.ofMinutes(10));

        when(ops.get("inline:q:" + q)).thenReturn("{\"a\":1}");
        assertEquals("{\"a\":1}", store.find(q).orElseThrow());
        assertTrue(store.find(UUID.randomUUID()).isEmpty());
    }

    @Test
    void redisDownDoesNotThrow() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = ops(redis);
        when(ops.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        doThrow(new RedisConnectionFailureException("down")).when(ops).set(anyString(), anyString(), any(Duration.class));
        RedisInlineStore store = new RedisInlineStore(redis);
        UUID id = UUID.randomUUID();

        assertTrue(store.getCache(id, "q", "", null).isEmpty());
        assertTrue(store.find(id).isEmpty());
        assertDoesNotThrow(() -> store.putCache(id, "q", "", null, "{}", Duration.ofSeconds(1)));
        assertDoesNotThrow(() -> store.register(id, "{}", Duration.ofSeconds(1)));
    }
}
