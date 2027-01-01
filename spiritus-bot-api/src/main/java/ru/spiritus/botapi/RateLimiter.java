package ru.spiritus.botapi;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * #714: лимиты действий бота (как в Telegram): ~30/с на бота, 1/с на личный чат, 20/мин на группу или канал.
 * Скользящие окна в памяти одного инстанса; число ключей ограничено (старейшие вытесняются).
 */
@Component
public class RateLimiter {
    static final int BOT_PER_SECOND = 30;
    static final int PRIVATE_PER_SECOND = 1;
    static final int GROUP_PER_MINUTE = 20;
    static final int MAX_KEYS = 50_000;

    private final Clock clock;
    private final Map<String, Deque<Long>> windows = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Deque<Long>> eldest) {
            return size() > MAX_KEYS;
        }
    };

    @Autowired
    public RateLimiter() {
        this(Clock.systemUTC());
    }

    RateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Регистрирует действие. Возвращает 0 — можно, иначе целое число секунд ожидания (>= 1); при отказе ничего не записывается.
     * chatId == null — лимит только на бота (answerCallbackQuery, answerInlineQuery).
     */
    public synchronized int acquire(UUID botId, UUID chatId, boolean privateChat) {
        long now = clock.millis();
        String botKey = "b:" + botId;
        long wait = waitMillis(botKey, now, BOT_PER_SECOND, 1000);
        String chatKey = null;
        if (chatId != null) {
            chatKey = "c:" + botId + ":" + chatId;
            wait = Math.max(wait, privateChat ? waitMillis(chatKey, now, PRIVATE_PER_SECOND, 1000)
                    : waitMillis(chatKey, now, GROUP_PER_MINUTE, 60_000));
        }
        if (wait > 0) return (int) Math.max(1, (wait + 999) / 1000);
        record(botKey, now);
        if (chatKey != null) record(chatKey, now);
        return 0;
    }

    public synchronized void reset() {
        windows.clear();
    }

    private long waitMillis(String key, long now, int limit, long windowMs) {
        Deque<Long> q = windows.get(key);
        if (q == null) return 0;
        while (!q.isEmpty() && q.peekFirst() <= now - windowMs) q.pollFirst();
        if (q.size() < limit) return 0;
        // место освободится, когда самая старая отметка выйдет из окна
        return q.peekFirst() + windowMs - now;
    }

    private void record(String key, long now) {
        windows.computeIfAbsent(key, k -> new ArrayDeque<>()).addLast(now);
    }
}
