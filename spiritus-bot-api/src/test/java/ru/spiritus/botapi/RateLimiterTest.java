package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #714: три вида окон и расчёт retry_after (часы подменены). */
class RateLimiterTest {
    static class MutableClock extends Clock {
        long now = 1_000_000;
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.ofEpochMilli(now); }
        @Override public long millis() { return now; }
    }

    final MutableClock clock = new MutableClock();
    final RateLimiter limiter = new RateLimiter(clock);
    final UUID bot = UUID.randomUUID();

    @Test
    void privateChatAllowsOnePerSecond() {
        UUID chat = UUID.randomUUID();
        assertEquals(0, limiter.acquire(bot, chat, true));
        clock.now += 300;
        int wait = limiter.acquire(bot, chat, true);
        assertEquals(1, wait);
        clock.now += 700;
        assertEquals(0, limiter.acquire(bot, chat, true));
    }

    @Test
    void groupAllowsTwentyPerMinuteAndRetryAfterIsCeiled() {
        UUID chat = UUID.randomUUID();
        for (int i = 0; i < 20; i++) {
            assertEquals(0, limiter.acquire(bot, chat, false));
            clock.now += 100;
        }
        // самая старая отметка — 2000 мс назад, ждать ещё 58 с
        int wait = limiter.acquire(bot, chat, false);
        assertEquals(58, wait);
        clock.now += 58_000;
        assertEquals(0, limiter.acquire(bot, chat, false));
    }

    @Test
    void botAllowsThirtyPerSecondAcrossChats() {
        for (int i = 0; i < 30; i++) assertEquals(0, limiter.acquire(bot, UUID.randomUUID(), true));
        int wait = limiter.acquire(bot, UUID.randomUUID(), true);
        assertEquals(1, wait);
        // другой бот не затронут; ответы без чата тоже считаются на бота
        assertEquals(0, limiter.acquire(UUID.randomUUID(), null, false));
        assertTrue(limiter.acquire(bot, null, false) >= 1);
        clock.now += 1000;
        assertEquals(0, limiter.acquire(bot, null, false));
    }

    @Test
    void rejectedCallDoesNotConsumeQuota() {
        UUID chat = UUID.randomUUID();
        assertEquals(0, limiter.acquire(bot, chat, true));
        for (int i = 0; i < 50; i++) assertTrue(limiter.acquire(bot, chat, true) >= 1);
        clock.now += 1000;
        assertEquals(0, limiter.acquire(bot, chat, true));
    }
}
