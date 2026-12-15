package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.UUID;

/**
 * Лёгкое событие чата для реалтайма (#4): уходит в RabbitMQ с ключом {@code chat.<type>},
 * spiritus-notification рассылает его участникам по SSE под именем {@code type}.
 * Без тела сообщения: клиент сам подтягивает изменённое сообщение по REST (в SECRET тело зашифровано).
 *
 * @param type      {@link #MESSAGE_UPDATED}, {@link #MESSAGE_DELETED}, {@link #MESSAGE_REACTIONS}, {@link #CHAT_READ}, {@link #CHAT_TYPING}
 * @param messageId для message.* — изменённое сообщение, иначе null
 * @param at        момент события; для chat.read — граница прочтения (lastReadAt)
 */
public record ChatEvent(String type, UUID chatId, UUID actorId, UUID messageId, Instant at) {
    public static final String MESSAGE_UPDATED = "message.updated";
    public static final String MESSAGE_DELETED = "message.deleted";
    /** Реакции на сообщение изменились (#9). */
    public static final String MESSAGE_REACTIONS = "message.reactions";
    public static final String CHAT_READ = "chat.read";
    public static final String CHAT_TYPING = "chat.typing";
}
