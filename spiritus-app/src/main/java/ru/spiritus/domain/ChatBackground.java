package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * #318: фон чата пользователя. [chatId] null — общий фон для всех чатов. [spec] — JSON-описание фона
 * (клиентский формат: тип color/gradient/image, цвета, угол, attachmentId, размытие, затемнение);
 * сервер проверяет только размер и тип.
 */
public class ChatBackground {
    public static final int MAX_SPEC_LENGTH = 2000;

    private final UUID id;
    private final UUID userId;
    private final UUID chatId;
    private String spec;
    private Instant updatedAt;

    public ChatBackground(UUID id, UUID userId, UUID chatId, String spec, Instant updatedAt) {
        this.id = id; this.userId = userId; this.chatId = chatId; this.spec = spec; this.updatedAt = updatedAt;
    }

    public static ChatBackground create(UUID userId, UUID chatId, String spec, Instant now) {
        return new ChatBackground(UUID.randomUUID(), userId, chatId, spec, now);
    }

    public void update(String spec, Instant now) { this.spec = spec; this.updatedAt = now; }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getChatId() { return chatId; }
    public String getSpec() { return spec; }
    public Instant getUpdatedAt() { return updatedAt; }
}
