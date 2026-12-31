package ru.spiritus.infrastructure.memory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.RateLimiter;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Лимитер в памяти ({@code spiritus.bots.store=memory}) — для тестов и запуска без Redis. */
@Component
@ConditionalOnProperty(name = "spiritus.bots.store", havingValue = "memory")
public class InMemoryRateLimiter implements RateLimiter {
    private record Window(long resetAt, int count) {}

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        long now = System.currentTimeMillis();
        if (windows.size() > 10_000) windows.values().removeIf(w -> w.resetAt() <= now);
        Window w = windows.compute(key, (k, old) ->
                old == null || old.resetAt() <= now ? new Window(now + window.toMillis(), 1) : new Window(old.resetAt(), old.count() + 1));
        return w.count() <= limit;
    }
}
