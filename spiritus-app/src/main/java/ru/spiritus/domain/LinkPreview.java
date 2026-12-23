package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #19: превью ссылки сообщения (OpenGraph). imageStorageKey — ключ картинки в FileStorage (может быть null). */
public record LinkPreview(UUID messageId, String url, String title, String description, String siteName,
                          String imageStorageKey, Instant createdAt) {}
