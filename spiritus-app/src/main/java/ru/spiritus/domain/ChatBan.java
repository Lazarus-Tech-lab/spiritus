package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #748: бан пользователя в группе/канале; untilDate == null — навсегда. */
public record ChatBan(UUID chatId, UUID userId, UUID bannedBy, Instant untilDate, Instant createdAt) {
    public boolean isActive(Instant now) {
        return untilDate == null || untilDate.isAfter(now);
    }
}
