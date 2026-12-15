package ru.spiritus.notification.port.out;

import java.time.Instant;
import java.util.UUID;

/** Запись User.lastSeenAt в БД при отключении SSE (БД — источник истины, Redis — только дешёвый online). */
public interface LastSeenWriter {
    void markSeen(UUID userId, Instant when);
}
