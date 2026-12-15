package ru.spiritus.application.port.out;

import ru.spiritus.domain.Message;

/** Публикация событий в RabbitMQ после коммита TX (arch_queue): message.created и лёгкие события (#4, #48). */
public interface MessageEventPublisher {
    void publishMessageCreated(Message message);

    /** Лёгкое событие без записи в БД (правка, удаление, прочтение, «печатает…», chat.updated, user.updated, message.created для автора); после коммита TX, если она есть. */
    void publishChatEvent(ChatEvent event);
}
