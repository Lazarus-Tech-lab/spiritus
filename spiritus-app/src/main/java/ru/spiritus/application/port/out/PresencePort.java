package ru.spiritus.application.port.out;

import java.util.UUID;

/** Presence в Redis (arch_cache): online-статус с TTL. Ставит и снимает клиент на переднем плане (#93). */
public interface PresencePort {
    void touch(UUID userId);
    void delete(UUID userId);
    boolean isOnline(UUID userId);
}
