package ru.spiritus.application.port.out;

import java.util.UUID;

/** Presence в Redis (arch_cache): online-статус с TTL. */
public interface PresencePort {
    void touch(UUID userId);
    boolean isOnline(UUID userId);
}
