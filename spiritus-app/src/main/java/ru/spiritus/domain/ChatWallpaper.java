package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #405: фон чата от администратора (канал, группа): spec — JSON клиента, attachmentId — картинка фона, если есть. */
public record ChatWallpaper(UUID chatId, String spec, UUID attachmentId, UUID updatedBy, Instant updatedAt) {}
