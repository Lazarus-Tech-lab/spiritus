package ru.spiritus.infrastructure.memory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.InlineStore;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Хранилище inline в памяти ({@code spiritus.bots.store=memory}) — для тестов и запуска без Redis. */
@Component
@ConditionalOnProperty(name = "spiritus.bots.store", havingValue = "memory")
public class InMemoryInlineStore implements InlineStore {
    private record Entry(String json, long expiresAt) {}

    private final Map<String, Entry> data = new ConcurrentHashMap<>();

    private static String cacheKey(UUID botId, String query, String offset, UUID userId) {
        return "c:" + botId + ":" + (userId == null ? "all" : userId) + ":" + offset.length() + ":" + offset + ":" + query;
    }

    private void put(String key, String json, Duration ttl) {
        long now = System.currentTimeMillis();
        if (data.size() > 10_000) data.values().removeIf(e -> e.expiresAt() <= now);
        data.put(key, new Entry(json, now + ttl.toMillis()));
    }

    private Optional<String> get(String key) {
        Entry e = data.get(key);
        if (e == null) return Optional.empty();
        if (e.expiresAt() <= System.currentTimeMillis()) {
            data.remove(key, e);
            return Optional.empty();
        }
        return Optional.of(e.json());
    }

    @Override
    public Optional<String> getCache(UUID botId, String query, String offset, UUID userId) {
        return get(cacheKey(botId, query, offset, userId));
    }

    @Override
    public void putCache(UUID botId, String query, String offset, UUID userId, String json, Duration ttl) {
        put(cacheKey(botId, query, offset, userId), json, ttl);
    }

    @Override
    public void register(UUID queryId, String json, Duration ttl) {
        put("q:" + queryId, json, ttl);
    }

    @Override
    public Optional<String> find(UUID queryId) {
        return get("q:" + queryId);
    }
}
