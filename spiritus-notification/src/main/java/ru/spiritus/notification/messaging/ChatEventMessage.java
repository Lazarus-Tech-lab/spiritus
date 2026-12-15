package ru.spiritus.notification.messaging;

import java.time.Instant;
import java.util.UUID;

/**
 * Лёгкое событие чата из RabbitMQ (ключ chat.&lt;type&gt;, #4): message.updated, message.deleted, chat.read, chat.typing.
 * Формат совпадает с ru.spiritus.application.port.out.ChatEvent основного приложения; в SSE уходит как есть.
 */
public record ChatEventMessage(String type, UUID chatId, UUID actorId, UUID messageId, Instant at) {
    public static final String CHAT_TYPING = "chat.typing";
}
