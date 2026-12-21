package ru.spiritus.application.port.out;

import java.util.UUID;

/** Presence в Redis (arch_cache): online-статус с TTL. Ставит и снимает клиент на переднем плане (#93). */
public interface PresencePort {
    void touch(UUID userId);
    void delete(UUID userId);
    boolean isOnline(UUID userId);

    /** #204: кто из пользователей онлайн — одним запросом (по умолчанию — по одному). */
    default java.util.Set<UUID> onlineAmong(java.util.Collection<UUID> userIds) {
        java.util.Set<UUID> online = new java.util.HashSet<>();
        for (UUID id : userIds) if (isOnline(id)) online.add(id);
        return online;
    }
}
