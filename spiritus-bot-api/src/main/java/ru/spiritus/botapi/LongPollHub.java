package ru.spiritus.botapi;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/** Ожидающие getUpdates по ботам. {@link #wake} после вставки обновления даёт им шанс завершиться. */
@Component
public class LongPollHub {
    /** tryComplete возвращает true, когда запрос завершён (ответ отправлен) — тогда ожидание снимается. */
    public interface Waiter extends BooleanSupplier {
        /** Завершить ожидание пустым ответом (logOut/close). */
        default void release() {}
    }

    private final Map<UUID, List<Waiter>> waiters = new ConcurrentHashMap<>();

    public void register(UUID botUserId, Waiter w) {
        waiters.computeIfAbsent(botUserId, k -> new CopyOnWriteArrayList<>()).add(w);
    }

    public void remove(UUID botUserId, Waiter w) {
        List<Waiter> l = waiters.get(botUserId);
        if (l != null) l.remove(w);
    }

    public void wake(UUID botUserId) {
        List<Waiter> l = waiters.get(botUserId);
        if (l == null) return;
        for (Waiter w : l) {
            if (w.getAsBoolean()) l.remove(w);
        }
    }

    /** logOut/close: завершает все ждущие getUpdates бота пустым ответом. */
    public void releaseAll(UUID botUserId) {
        List<Waiter> l = waiters.remove(botUserId);
        if (l == null) return;
        for (Waiter w : l) w.release();
    }

    int waiting(UUID botUserId) {
        List<Waiter> l = waiters.get(botUserId);
        return l == null ? 0 : l.size();
    }
}
