package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Лёгкое событие чата для реалтайма (#4): уходит в RabbitMQ с ключом {@code chat.<type>},
 * spiritus-notification рассылает его участникам по SSE под именем {@code type}.
 * Без тела сообщения: клиент сам подтягивает изменённое сообщение по REST (в SECRET тело зашифровано).
 *
 * @param type      {@link #MESSAGE_CREATED}, {@link #MESSAGE_UPDATED}, {@link #MESSAGE_DELETED}, {@link #MESSAGE_REACTIONS}, {@link #CHAT_READ}, {@link #CHAT_TYPING}, {@link #CHAT_UPDATED}, {@link #USER_UPDATED}
 * @param chatId    для пользовательских событий null; для {@link #USER_UPDATED} — всегда null
 * @param actorId   инициатор изменения (для user.updated — сам пользователь)
 * @param messageId для message.* — изменённое сообщение, иначе null
 * @param at        момент события; для chat.read — граница прочтения (lastReadAt)
 * @param recipientIds #605: явные получатели в дополнение к участникам чата (удаление чата/выход: участников в БД уже нет); null — как раньше
 */
public record ChatEvent(String type, UUID chatId, UUID actorId, UUID messageId, Instant at, List<UUID> recipientIds) {
    public ChatEvent(String type, UUID chatId, UUID actorId, UUID messageId, Instant at) {
        this(type, chatId, actorId, messageId, at, null);
    }

    /** Новое сообщение (#48): получателям — через notification.created, автору — сюда (его другие устройства). */
    public static final String MESSAGE_CREATED = "message.created";
    public static final String MESSAGE_UPDATED = "message.updated";
    public static final String MESSAGE_DELETED = "message.deleted";
    /** Реакции на сообщение изменились (#9). */
    public static final String MESSAGE_REACTIONS = "message.reactions";
    public static final String CHAT_READ = "chat.read";
    public static final String CHAT_TYPING = "chat.typing";
    /** Чат изменён (#48): создание, участники, роли, настройки канала — клиент перечитывает список/чат. */
    public static final String CHAT_UPDATED = "chat.updated";
    /** Профиль пользователя изменён (#48): displayName/statusText/аватарка/папки; chatId=null, actorId — сам пользователь. */
    public static final String USER_UPDATED = "user.updated";
    /** #424: темы форума изменились (создание/правка/закрытие/удаление, включение форума) — клиент перечитывает список тем. */
    public static final String CHAT_TOPICS = "chat.topics";
}
