package ru.spiritus.infrastructure.presence;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/** #334: musicAmong — один MGET на всю пачку, без поштучных запросов. */
class RedisPresenceAdapterTest {
    @Test
    @SuppressWarnings("unchecked")
    void musicAmongUsesSingleMultiGet() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        when(ops.multiGet(anyList())).thenReturn(Arrays.asList("Muse — Uprising", null, "Queen — Radio"));

        var res = new RedisPresenceAdapter(redis, 150).musicAmong(List.of(a, b, c, a));

        assertEquals(2, res.size());
        assertEquals("Muse — Uprising", res.get(a));
        assertNull(res.get(b));
        assertEquals("Queen — Radio", res.get(c));
        verify(ops, times(1)).multiGet(List.of("music:" + a, "music:" + b, "music:" + c));
        verify(ops, never()).get(any());
        verify(redis, never()).hasKey(any());
    }

    @Test
    void musicAmongEmptyDoesNotTouchRedis() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        assertTrue(new RedisPresenceAdapter(redis, 150).musicAmong(List.of()).isEmpty());
        verifyNoInteractions(redis);
    }
}
