package ru.spiritus.application.port.out;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/** Общее хранилище inline-режима (#715): кеш ответов ботов и реестр queryId. Значения — JSON-строки. */
public interface InlineStore {
    /** Кеш ответа; {@code userId == null} — общий кеш, иначе персональный (isPersonal). Сбой хранилища — пусто. */
    Optional<String> getCache(UUID botId, String query, String offset, UUID userId);

    void putCache(UUID botId, String query, String offset, UUID userId, String json, Duration ttl);

    void register(UUID queryId, String json, Duration ttl);

    Optional<String> find(UUID queryId);
}
