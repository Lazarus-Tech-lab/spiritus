package ru.spiritus.notification.port.out;

import java.util.UUID;

/** Presence в Redis (arch_cache): ключ presence:{userId} с TTL ~150 с, продлевается heartbeat'ом SSE. */
public interface PresencePort {
    void touch(UUID userId);
    void delete(UUID userId);
    boolean isOnline(UUID userId);
}
